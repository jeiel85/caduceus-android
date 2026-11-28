package com.jeiel85.caduceus.data.net

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Extra headers an access proxy in front of the dashboard asks for on every HTTP and WebSocket
 * request — e.g. Cloudflare Access `CF-Access-Client-Id` / `CF-Access-Client-Secret`. Same rule as
 * Hermes Desktop's "Extra gateway headers": names the transport or Hermes manage are refused,
 * because the app already sends its own `Authorization` and a second one would replace it.
 */
object ProxyHeaders {
  val RESERVED = setOf(
    "authorization", "cookie", "host", "origin", "referer", "x-hermes-session-token",
    "connection", "upgrade", "content-length", "transfer-encoding", "te", "proxy-connection",
  )
  private val token = Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]+$")

  sealed interface Parsed {
    data class Ok(val headers: Map<String, String>) : Parsed
    /** [line] is 1-based; [reserved] tells "not allowed" apart from "not a header line". */
    data class Bad(val line: Int, val reserved: Boolean) : Parsed
  }

  /** One `Name: value` per line; blank lines are skipped. */
  fun parse(text: String): Parsed {
    val out = linkedMapOf<String, String>()
    text.lines().forEachIndexed { i, raw ->
      val line = raw.trim()
      if (line.isEmpty()) return@forEachIndexed
      val colon = line.indexOf(':')
      if (colon <= 0) return Parsed.Bad(i + 1, reserved = false)
      val name = line.substring(0, colon).trim()
      val value = line.substring(colon + 1).trim()
      if (!token.matches(name) || value.isEmpty() || value.any { it == '\r' || it == '\n' }) return Parsed.Bad(i + 1, reserved = false)
      if (name.lowercase() in RESERVED || name.lowercase().startsWith("sec-websocket-")) return Parsed.Bad(i + 1, reserved = true)
      out[name] = value
    }
    return Parsed.Ok(out)
  }

  fun sameOrigin(url: HttpUrl, origin: HttpUrl) = url.host == origin.host && url.port == origin.port

  fun format(headers: Map<String, String>): String = headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }

  /**
   * Adds [headers] only to requests for [origin]'s host and port. Register it with
   * `addNetworkInterceptor`: an application interceptor sees only the first request, and OkHttp
   * keeps custom headers when it follows a redirect to another host.
   */
  fun interceptor(origin: HttpUrl, headers: Map<String, String>) = Interceptor { chain ->
    val req = chain.request()
    if (headers.isEmpty() || !sameOrigin(req.url, origin)) return@Interceptor chain.proceed(req)
    chain.proceed(req.newBuilder().apply { headers.forEach { (k, v) -> header(k, v) } }.build())
  }

  /**
   * Tells a refusal by a proxy apart from Hermes' own: Hermes answers JSON (`{"detail": …}`), a
   * proxy answers HTML, a `WWW-Authenticate: Basic` challenge, or a redirect to its sign-in host.
   */
  fun looksLikeProxy(resp: Response, origin: HttpUrl, body: String): Boolean {
    if (!sameOrigin(resp.request.url, origin)) return true
    val challenge = resp.header("WWW-Authenticate").orEmpty()
    if (challenge.isNotEmpty() && !challenge.startsWith("Bearer", ignoreCase = true)) return true
    if (resp.code == 407) return true
    val type = resp.header("Content-Type").orEmpty()
    return !type.contains("json", ignoreCase = true) && !body.trimStart().startsWith("{")
  }
}

/** A connect failure the UI explains by [code] (see `failureText`); [detail] fills its placeholder. */
class LinkException(message: String, val code: String, val detail: String? = null) : Exception(message)

/** `0.23.4`, `v0.23.4-canary` → (0, 23); null when it cannot be read. */
fun parseVersion(raw: String): Pair<Int, Int>? {
  val m = Regex("(\\d+)\\.(\\d+)").find(raw) ?: return null
  return m.groupValues[1].toInt() to m.groupValues[2].toInt()
}

/** Native sign-in, ws-tickets and server requests all need Hermes v0.23 or later. */
fun isSupportedVersion(raw: String): Boolean {
  val (major, minor) = parseVersion(raw) ?: return true
  return major > 0 || minor >= 23
}
