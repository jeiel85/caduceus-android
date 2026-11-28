package com.jeiel85.caduceus.data

import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.Tokens
import com.jeiel85.caduceus.data.net.AuthException
import com.jeiel85.caduceus.data.net.AuthMode
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.HermesAuth
import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.data.ssh.SshTunnel
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.data.store.ServerStore
import kotlinx.coroutines.Dispatchers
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
  data class Failed(val server: ServerConfig, val message: String, val needsSignIn: Boolean = false, val code: String? = null) : LinkState
}

/** One live link to the active server: optional SSH tunnel → origin → bearer tokens → REST/WS. */
class Connection(private val http: OkHttpClient, private val store: ServerStore) {
  private val auth = HermesAuth(http)
  private val lock = Mutex()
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
        val origin = openOrigin(server)
        this@Connection.origin = origin
        _state.value = LinkState.Connecting("auth")
        val mode = auth.authMode(origin)
        val tokens = when (mode) {
          AuthMode.Open -> null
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
        val source = StoredTokens(server, origin, tokens, mode)
        val api = HermesApi(http, origin, source)
        _state.value = LinkState.Connecting("status")
        val status = api.status()
        this@Connection.api = api
        _state.value = LinkState.Online(server, status.version)
      }.onFailure { e ->
        _state.value = LinkState.Failed(
          server, e.message ?: e.javaClass.simpleName,
          needsSignIn = e is AuthException && e.kind in setOf(AuthException.Kind.EXPIRED, AuthException.Kind.BAD_CREDENTIALS),
          code = failureCode(e),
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
      val ticket = runCatching { api.wsTicket() }.getOrNull()
      HermesSocket(http).also { it.connect(origin, ticket); socket = it }
    }
  }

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
    /** Stable code for a connect failure so the UI can explain it in the user's language. */
    fun failureCode(e: Throwable): String? = when {
      e is AuthException -> "auth_" + e.kind.name.lowercase()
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
      val parts = host.split('.').mapNotNull { it.toIntOrNull() }
      if (parts.size != 4) return false
      val (a, b) = parts[0] to parts[1]
      return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 100 && b in 64..127)
    }
  }
}
