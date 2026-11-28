package com.jeiel85.caduceus.data.net

import com.jeiel85.caduceus.data.model.Tokens
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64 as AndroidBase64

class AuthException(message: String, val kind: Kind) : Exception(message) {
  enum class Kind { BAD_CREDENTIALS, RATE_LIMITED, UNSUPPORTED, SERVER, EXPIRED, BAD_TOKEN, USE_TOKEN, KEY_LOST }
}

/** How the dashboard wants to be authenticated, read from `/api/auth/providers`. */
sealed interface AuthMode {
  /** The dashboard has no auth gate (loopback bind or `--insecure`). */
  data object Open : AuthMode
  data class Password(val provider: String, val displayName: String) : AuthMode
  /** Only OAuth-style providers (e.g. Nous) — needs a browser; not supported in the MVP. */
  data class BrowserOnly(val providers: List<String>) : AuthMode
  /** Only the deployment session-token provider (`HERMES_DASHBOARD_SESSION_TOKEN`): sign in with the token instead. */
  data object TokenOnly : AuthMode
}

/**
 * Hermes dashboard native-app sign-in (RFC 8252 + PKCE), done entirely over HTTP without a
 * browser for password providers:
 *
 * 1. `GET /auth/native/authorize` with an S256 challenge and a loopback redirect → the server
 *    stores a pending broker in its PKCE cookie and sends us to `/login`.
 * 2. `POST /auth/password-login` with that cookie → `{"next": "<redirect>?code=…&state=…"}`.
 *    Nothing listens on the loopback address; we only read the code out of `next`.
 * 3. `POST /auth/native/token` with the code + verifier → bearer access/refresh tokens.
 *
 * Verified against Hermes Agent v0.23.4 (hermes_cli/dashboard_auth/routes.py).
 */
class HermesAuth(private val base: OkHttpClient) {
  private val json = "application/json".toMediaType()

  /**
   * Reads the public `/api/status` before signing in: returns the Hermes version (null when this
   * build gates the route), and throws [LinkException] when something other than Hermes answered:
   * an access proxy asking for its own credentials, or a different web server on that address.
   */
  fun probe(origin: HttpUrl): String? {
    val req = Request.Builder().url(origin.resolve("/api/status")!!).get().build()
    base.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (ProxyHeaders.looksLikeProxy(resp, origin, body)) {
        if (resp.code in 401..407 || !ProxyHeaders.sameOrigin(resp.request.url, origin)) {
          throw LinkException("A proxy in front of Hermes refused the request (HTTP ${resp.code}).", "proxy_auth", resp.code.toString())
        }
        throw LinkException("This address does not answer like a Hermes dashboard (HTTP ${resp.code}).", "not_hermes", resp.code.toString())
      }
      if (!resp.isSuccessful) return null
      return runCatching { JSONObject(body).optString("version") }.getOrNull()?.ifEmpty { null }
    }
  }

  fun authMode(origin: HttpUrl): AuthMode {
    val req = Request.Builder().url(origin.resolve("/api/auth/providers")!!).get().build()
    base.newCall(req).execute().use { resp ->
      if (resp.code == 404) return AuthMode.Open
      if (!resp.isSuccessful) throw AuthException("providers: HTTP ${resp.code}", AuthException.Kind.SERVER)
      val arr = JSONObject(resp.body!!.string()).optJSONArray("providers") ?: return AuthMode.Open
      if (arr.length() == 0) return AuthMode.Open
      for (i in 0 until arr.length()) {
        val p = arr.getJSONObject(i)
        if (p.optBoolean("supports_password")) return AuthMode.Password(p.getString("name"), p.optString("display_name"))
      }
      val names = (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
      return if (names.all { it == SESSION_TOKEN_PROVIDER }) AuthMode.TokenOnly else AuthMode.BrowserOnly(names)
    }
  }

  fun signIn(origin: HttpUrl, provider: String, username: String, password: String): Tokens {
    val jar = MemoryCookieJar()
    val client = base.newBuilder().cookieJar(jar).followRedirects(false).followSslRedirects(false).build()
    val verifier = randomUrlSafe(48)
    val challenge = s256(verifier)
    val state = randomUrlSafe(16)
    val authorize = origin.resolve("/auth/native/authorize")!!.newBuilder()
      .addQueryParameter("provider", provider)
      .addQueryParameter("code_challenge", challenge)
      .addQueryParameter("code_challenge_method", "S256")
      .addQueryParameter("redirect_uri", LOOPBACK_REDIRECT)
      .addQueryParameter("state", state)
      .build()
    client.newCall(Request.Builder().url(authorize).get().build()).execute().use { resp ->
      if (resp.code !in 300..399) throw AuthException(
        "This dashboard does not offer native sign-in (HTTP ${resp.code}). Hermes v0.23 or later is required.",
        AuthException.Kind.UNSUPPORTED,
      )
    }
    val loginBody = JSONObject().put("provider", provider).put("username", username).put("password", password)
    val next = client.newCall(
      Request.Builder().url(origin.resolve("/auth/password-login")!!).post(loginBody.toString().toRequestBody(json)).build(),
    ).execute().use { resp ->
      when (resp.code) {
        200 -> JSONObject(resp.body!!.string()).optString("next")
        401 -> throw AuthException("Wrong username or password.", AuthException.Kind.BAD_CREDENTIALS)
        429 -> throw AuthException("Too many attempts. Wait a moment and try again.", AuthException.Kind.RATE_LIMITED)
        else -> throw AuthException("Sign-in failed (HTTP ${resp.code}).", AuthException.Kind.SERVER)
      }
    }
    val redirect = runCatching { next.toHttpUrl() }.getOrNull()
      ?: throw AuthException("The server returned no authorization code.", AuthException.Kind.SERVER)
    if (redirect.queryParameter("state") != state) throw AuthException("Sign-in state mismatch.", AuthException.Kind.SERVER)
    val code = redirect.queryParameter("code")
      ?: throw AuthException("The server returned no authorization code.", AuthException.Kind.SERVER)
    val tokenBody = JSONObject().put("code", code).put("code_verifier", verifier)
    return base.newCall(
      Request.Builder().url(origin.resolve("/auth/native/token")!!).post(tokenBody.toString().toRequestBody(json)).build(),
    ).execute().use { resp ->
      if (!resp.isSuccessful) throw AuthException("Token exchange failed (HTTP ${resp.code}).", AuthException.Kind.SERVER)
      parseTokens(JSONObject(resp.body!!.string()))
    }
  }

  fun refresh(origin: HttpUrl, tokens: Tokens): Tokens {
    val body = JSONObject().put("refresh_token", tokens.refreshToken).put("provider", tokens.provider)
    return base.newCall(
      Request.Builder().url(origin.resolve("/auth/native/refresh")!!).post(body.toString().toRequestBody(json)).build(),
    ).execute().use { resp ->
      when {
        resp.isSuccessful -> parseTokens(JSONObject(resp.body!!.string()))
        resp.code == 401 -> throw AuthException("Session expired. Sign in again.", AuthException.Kind.EXPIRED)
        else -> throw AuthException("Token refresh failed (HTTP ${resp.code}).", AuthException.Kind.SERVER)
      }
    }
  }

  companion object {
    /** Never listened on: the code is read from the `next` URL the server returns. */
    const val LOOPBACK_REDIRECT = "http://127.0.0.1:53682/callback"

    /** plugins/dashboard_auth/session_token: accepts the deployment token as bearer or `?token=`. */
    const val SESSION_TOKEN_PROVIDER = "session-token"

    fun parseTokens(o: JSONObject) = Tokens(
      accessToken = o.getString("access_token"),
      refreshToken = o.optString("refresh_token"),
      expiresAtEpochSec = o.optLong("expires_at"),
      provider = o.optString("provider"),
    )

    fun s256(verifier: String): String = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun randomUrlSafe(bytes: Int): String = b64url(ByteArray(bytes).also { SecureRandom().nextBytes(it) })

    private fun b64url(bytes: ByteArray): String =
      AndroidBase64.encodeToString(bytes, AndroidBase64.URL_SAFE or AndroidBase64.NO_PADDING or AndroidBase64.NO_WRAP)
  }
}

private class MemoryCookieJar : CookieJar {
  private val cookies = mutableListOf<Cookie>()
  @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
    cookies.forEach { c -> this.cookies.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path } }
    this.cookies += cookies
  }
  @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.filter { it.matches(url) }
}
