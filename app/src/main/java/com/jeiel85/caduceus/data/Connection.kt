package com.jeiel85.caduceus.data

import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.Tokens
import com.jeiel85.caduceus.data.net.ApiException
import com.jeiel85.caduceus.data.net.AuthException
import com.jeiel85.caduceus.data.net.AuthMode
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.HermesAuth
import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.LinkException
import com.jeiel85.caduceus.data.net.ProxyHeaders
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.data.net.isSupportedVersion
import com.jeiel85.caduceus.data.ssh.SshTunnel
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.data.store.ServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

sealed interface LinkState {
  data object Idle : LinkState
  data class Connecting(val step: String) : LinkState
  data class Online(val server: ServerConfig, val version: String) : LinkState
  data class Failed(
    val server: ServerConfig, val message: String, val needsSignIn: Boolean = false, val code: String? = null, val detail: String? = null,
  ) : LinkState
}

/** One live link to the active server: optional SSH tunnel → origin → bearer tokens → REST/WS. */
class Connection(private val baseHttp: OkHttpClient, private val store: ServerStore) {
  private val lock = Mutex()
  /** [baseHttp] plus the active server's proxy headers; replaced on every [connect]. */
  private var http: OkHttpClient = baseHttp
  private var auth = HermesAuth(baseHttp)
  /** Set in token mode: the deployment token also authorizes the `/api/ws` upgrade (`?token=`). */
  private var sessionToken: String? = null
  /** The active server's proxy headers, also needed on the WebSocket upgrade (see [HermesSocket.connect]). */
  private var proxyHeaders: Map<String, String> = emptyMap()
  private var tunnel: SshTunnel? = null
  private var socket: HermesSocket? = null

  private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
  val state: StateFlow<LinkState> = _state.asStateFlow()

  var api: HermesApi? = null
    private set
  var origin: HttpUrl? = null
    private set

  /** Connects to [server]; signs in with [password] when given, else with stored tokens/password. */
  suspend fun connect(server: ServerConfig, password: String? = null): Result<Unit> = lock.withLock {
    withContext(Dispatchers.IO) {
      teardown()
      runCatching {
        // Secrets the Keystore can no longer open (lock screen removed, credentials cleared): say so,
        // drop them, and ask for a fresh sign-in instead of failing later with "wrong password".
        val lost = store.unreadableSecrets(server.id)
        if (lost.isNotEmpty()) {
          store.clearSecrets(server.id, lost)
          // A password or token typed just now replaces the lost sign-in; lost SSH secrets or proxy headers do not.
          val replaced = if (password != null) setOf(Secret.DASHBOARD_PASSWORD, Secret.SESSION_TOKEN, Secret.TOKENS) else emptySet()
          if ((lost - replaced).isNotEmpty()) throw AuthException("Saved sign-in can no longer be decrypted on this device.", AuthException.Kind.KEY_LOST)
        }
        val origin = openOrigin(server)
        this@Connection.origin = origin
        // A network interceptor runs for every hop, so a redirect to another host or port never gets the headers.
        proxyHeaders = store.extraHeaders(server.id)
        http = baseHttp.newBuilder().addNetworkInterceptor(ProxyHeaders.interceptor(origin, proxyHeaders)).build()
        auth = HermesAuth(http)
        _state.value = LinkState.Connecting("auth")
        auth.probe(origin)?.let { v ->
          if (!isSupportedVersion(v)) throw LinkException("Hermes $v is too old; v0.23 or later is required.", "old_version", v)
        }
        val source: TokenSource = if (server.auth == AuthKind.TOKEN) {
          val token = password ?: store.secret(server.id, Secret.SESSION_TOKEN)
            ?: throw AuthException("Enter the session token to continue.", AuthException.Kind.EXPIRED)
          if (password != null) store.putSecret(server.id, Secret.SESSION_TOKEN, password)
          sessionToken = token
          FixedToken(token)
        } else {
          sessionToken = null
          val mode = auth.authMode(origin)
          StoredTokens(server, origin, passwordTokens(server, origin, password, mode), mode)
        }
        val api = HermesApi(http, origin, source)
        _state.value = LinkState.Connecting("status")
        val status = api.status()
        // /api/status is public, so prove the credentials on a gated route before saying "online".
        runCatching { api.profiles() }.onFailure { e ->
          if (e is ApiException && e.code == 401) {
            throw if (server.auth == AuthKind.TOKEN) AuthException("The session token was not accepted.", AuthException.Kind.BAD_TOKEN)
            else AuthException("Session expired. Sign in again.", AuthException.Kind.EXPIRED)
          }
          if (e is LinkException) throw e
        }
        this@Connection.api = api
        _state.value = LinkState.Online(server, status.version)
      }.onFailure { e ->
        _state.value = LinkState.Failed(
          server, e.message ?: e.javaClass.simpleName,
          needsSignIn = e is AuthException && e.kind in SIGN_IN_KINDS,
          code = failureCode(e), detail = (e as? LinkException)?.detail,
        )
        teardown()
      }
    }
  }

  /** A connected gateway socket (one per app, reopened when it drops). */
  suspend fun socket(): HermesSocket = lock.withLock {
    socket?.takeIf { it.state.value == HermesSocket.State.READY }?.let { return it }
    val api = api ?: throw IllegalStateException("Not connected")
    val origin = origin!!
    withContext(Dispatchers.IO) {
      socket?.close()
      // A dashboard without auth has no ticket route (4xx): connect without one. A network or 5xx
      // failure is thrown so the chat retries, instead of an upgrade without a ticket being refused.
      val credential = sessionToken?.let { "token" to it }
        ?: try { "ticket" to api.wsTicket() } catch (e: ApiException) { if (e.code in 400..499) null else throw e }
      HermesSocket(http).also { it.connect(origin, credential, proxyHeaders); socket = it }
    }
  }

  /**
   * Opens another dashboard WebSocket (a plugin's, e.g. `/api/plugins/kanban/events`) with the same
   * credential, proxy headers and no-redirect rule as `/api/ws`. The caller owns the socket.
   */
  suspend fun openWebSocket(path: String, query: Map<String, String>, listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
    val (api, origin, headers, token, client) = lock.withLock {
      val a = api ?: throw IllegalStateException("Not connected")
      Quint(a, origin!!, proxyHeaders, sessionToken, http)
    }
    return withContext(Dispatchers.IO) {
      val credential = token?.let { "token" to it }
        ?: try { "ticket" to api.wsTicket() } catch (e: ApiException) { if (e.code in 400..499) null else throw e }
      val url = origin.newBuilder().encodedPath(path).apply {
        credential?.let { addQueryParameter(it.first, it.second) }
        query.forEach { (k, v) -> addQueryParameter(k, v) }
      }.build().toString().replaceFirst("http", "ws")
      val request = okhttp3.Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
      val ws = client.newBuilder().followRedirects(false).followSslRedirects(false).build().newWebSocket(request, listener)
      // Cancelled while the ticket was fetched: the caller never gets this socket, so nobody else would close it.
      if (!isActive) ws.cancel()
      ws
    }
  }

  private data class Quint(val api: HermesApi, val origin: HttpUrl, val headers: Map<String, String>, val token: String?, val http: OkHttpClient)

  fun disconnect() {
    teardown()
    _state.value = LinkState.Idle
  }

  private fun teardown() {
    socket?.close(); socket = null
    tunnel?.close(); tunnel = null
    api = null
  }

  private fun openOrigin(server: ServerConfig): HttpUrl {
    val ssh = server.ssh
    if (ssh == null) {
      _state.value = LinkState.Connecting("http")
      return normalizeOrigin(server.baseUrl) ?: throw IllegalArgumentException("Invalid address: ${server.baseUrl}")
    }
    _state.value = LinkState.Connecting("ssh")
    val t = SshTunnel(
      ssh,
      password = if (ssh.auth == SshAuth.PASSWORD) store.secret(server.id, Secret.SSH_PASSWORD) else null,
      privateKey = if (ssh.auth == SshAuth.PRIVATE_KEY) store.secret(server.id, Secret.SSH_PRIVATE_KEY) else null,
      passphrase = store.secret(server.id, Secret.SSH_KEY_PASSPHRASE),
    )
    val port = t.open()
    tunnel = t
    t.acceptedFingerprint?.let { fp ->
      if (ssh.hostKeyFingerprint == null) store.upsert(server.copy(ssh = ssh.copy(hostKeyFingerprint = fp)))
    }
    return "http://127.0.0.1:$port/".toHttpUrlOrNull()!!
  }

  /** Password-provider tokens: [password] signs in now, else saved tokens, else the saved password. */
  private fun passwordTokens(server: ServerConfig, origin: HttpUrl, password: String?, mode: AuthMode): Tokens? = when (mode) {
    AuthMode.Open -> null
    AuthMode.TokenOnly -> throw AuthException("This dashboard signs in with a deployment session token.", AuthException.Kind.USE_TOKEN)
    is AuthMode.BrowserOnly -> throw AuthException(
      "This dashboard only offers browser sign-in (${mode.providers.joinToString()}). Enable a username/password provider.",
      AuthException.Kind.UNSUPPORTED,
    )
    is AuthMode.Password -> {
      val saved = store.tokens(server.id)
      when {
        password != null -> auth.signIn(origin, mode.provider, server.username, password).also {
          store.putSecret(server.id, Secret.DASHBOARD_PASSWORD, password)
        }
        saved != null -> saved
        else -> {
          val pw = store.secret(server.id, Secret.DASHBOARD_PASSWORD)
            ?: throw AuthException("Sign in to continue.", AuthException.Kind.EXPIRED)
          auth.signIn(origin, mode.provider, server.username, pw)
        }
      }.also { store.putTokens(server.id, it) }
    }
  }

  /** A deployment session token: sent as-is, never refreshed. */
  private class FixedToken(private val token: String) : TokenSource {
    override fun token() = token
    override fun invalidate() = Unit
  }

  private inner class StoredTokens(
    private val server: ServerConfig,
    private val origin: HttpUrl,
    @Volatile private var current: Tokens?,
    private val mode: AuthMode,
  ) : TokenSource {
    @Volatile private var stale = false

    @Synchronized override fun token(): String? {
      val t = current ?: return null
      val now = System.currentTimeMillis() / 1000
      if (!stale && (t.expiresAtEpochSec == 0L || t.expiresAtEpochSec - 60 > now)) return t.accessToken
      val renewed = runCatching { auth.refresh(origin, t) }.getOrElse {
        val pw = store.secret(server.id, Secret.DASHBOARD_PASSWORD)
        val provider = (mode as? AuthMode.Password)?.provider
        if (pw != null && provider != null) auth.signIn(origin, provider, server.username, pw) else throw it
      }
      current = renewed
      stale = false
      store.putTokens(server.id, renewed)
      return renewed.accessToken
    }

    override fun invalidate() { stale = true }
  }

  companion object {
    private val SIGN_IN_KINDS = setOf(
      AuthException.Kind.EXPIRED, AuthException.Kind.BAD_CREDENTIALS, AuthException.Kind.BAD_TOKEN,
      AuthException.Kind.USE_TOKEN, AuthException.Kind.KEY_LOST,
    )

    /** Stable code for a connect failure so the UI can explain it in the user's language. */
    fun failureCode(e: Throwable): String? = when {
      e is AuthException -> "auth_" + e.kind.name.lowercase()
      e is LinkException -> e.code
      e is com.jeiel85.caduceus.data.ssh.HostKeyChangedException || e.cause is com.jeiel85.caduceus.data.ssh.HostKeyChangedException -> "host_key"
      e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException ||
        e is java.net.NoRouteToHostException || (e is com.jcraft.jsch.JSchException && (e.message?.contains("timeout", true) == true || e.cause is java.io.IOException)) -> "unreachable"
      else -> null
    }

    /** Accepts `host:port`, `http(s)://host[:port][/…]`; returns the origin with a trailing slash. */
    fun normalizeOrigin(raw: String): HttpUrl? {
      val s = raw.trim().ifEmpty { return null }
      val withScheme = if (s.startsWith("http://") || s.startsWith("https://")) s else "https://$s"
      val u = withScheme.toHttpUrlOrNull() ?: return null
      return u.newBuilder().encodedPath("/").query(null).fragment(null).build()
    }

    /** True for addresses where plain http is acceptable: loopback, RFC1918/CGNAT (Tailscale), .local, *.ts.net. */
    fun isPrivateHost(host: String): Boolean {
      if (host == "localhost" || host.endsWith(".local") || host.endsWith(".ts.net") || host.endsWith(".internal")) return true
      // Exactly four numeric labels: `10.0.0.1.example.com` is a public name, not a private address.
      val labels = host.split('.')
      val parts = labels.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
      if (labels.size != 4 || parts.size != 4) return false
      val (a, b) = parts[0] to parts[1]
      return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 100 && b in 64..127)
    }
  }
}
