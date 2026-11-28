package com.jeiel85.caduceus.data

import android.net.Uri
import android.util.Base64
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import org.json.JSONObject

/**
 * Everything needed to add a server, carried by a QR code, a `caduceus://connect?d=…` link or a
 * pasted code (docs/DESIGN.md §5.5). Payload: base64url(JSON) with short keys, version 1:
 *
 * `{"v":1,"n":name,"u":dashboardUrl,"l":username,"p":password?,"s":{"h":host,"o":port,"l":user,"r":remoteHost,"q":remotePort}?}`
 *
 * The password is optional; the server-side generators leave it out unless asked, because a QR
 * on screen can be photographed.
 */
data class ConnectLink(
  val name: String,
  val url: String,
  val username: String,
  val password: String?,
  val ssh: SshConfig?,
) {
  fun encode(): String {
    val o = JSONObject().put("v", 1).put("n", name).put("u", url).put("l", username)
    password?.let { o.put("p", it) }
    ssh?.let { s -> o.put("s", JSONObject().put("h", s.host).put("o", s.port).put("l", s.user).put("r", s.remoteHost).put("q", s.remotePort)) }
    return Base64.encodeToString(o.toString().toByteArray(), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
  }

  fun toUri(): String = "caduceus://connect?d=" + encode()

  companion object {
    /** Accepts a full `caduceus://connect?d=…` link, an https landing link with `d=`, or the bare code. */
    fun parse(raw: String): ConnectLink? {
      val text = raw.trim()
      if (text.isEmpty()) return null
      val payload = when {
        text.startsWith("caduceus:", true) || text.startsWith("http", true) ->
          runCatching { Uri.parse(text).getQueryParameter("d") }.getOrNull() ?: Regex("[?&#]d=([A-Za-z0-9_-]+)").find(text)?.groupValues?.get(1)
        else -> text
      } ?: return null
      val json = runCatching {
        String(Base64.decode(payload.replace('+', '-').replace('/', '_'), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
      }.getOrNull() ?: return null
      val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
      if (o.optInt("v", 0) != 1) return null
      val s = o.optJSONObject("s")
      val ssh = s?.let {
        SshConfig(
          host = it.optString("h").ifEmpty { return null }, port = it.optInt("o", 22), user = it.optString("l"),
          auth = SshAuth.PASSWORD, remoteHost = it.optString("r", "127.0.0.1"), remotePort = it.optInt("q", 9119),
        )
      }
      val url = o.optString("u")
      if (url.isEmpty() && ssh == null) return null
      return ConnectLink(
        name = o.optString("n").ifEmpty { "Hermes" }, url = url, username = o.optString("l"),
        password = o.optString("p").ifEmpty { null }, ssh = ssh,
      )
    }
  }
}
