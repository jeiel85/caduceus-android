package com.jeiel85.caduceus.push

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A message Hermes' ntfy platform posted to our topic. Cron deliveries carry Hermes' wrapper
 * (cron/scheduler_delivery.py, v0.23.4): "Cronjob Response: <name>", "(job_id: <id>)", a rule, the
 * output, and a "To stop or manage this job…" footer. Anything else is shown as it is.
 */
data class PushMessage(val title: String?, val body: String, val jobId: String?, val profile: String? = null) {
  companion object {
    private val HEADER = Regex("""^Cronjob Response: (.+)\n\(job_id: ([^)\n]*)\)\n-+\n\n""")
    private val FOOTER = Regex("""\n\nTo stop or manage this job, send me a new message \(e\.g\. "stop reminder [^\n]*"\)\.\s*$""")

    fun parse(raw: String): PushMessage {
      hostAlert(raw)?.let { return it }
      val text = raw.replace("\r\n", "\n")
      val m = HEADER.find(text) ?: return PushMessage(null, text.trim(), null)
      val body = text.substring(m.range.last + 1).replace(FOOTER, "").trim()
      return PushMessage(m.groupValues[1].trim(), body, m.groupValues[2].trim().ifEmpty { null })
    }

    /**
     * A host alert copied to ntfy next to Telegram (docs/DECISIONS.md D-015):
     * `{"type":"caduceus.alert","profile":"mail","text":"…"}`. Null for anything else.
     */
    private fun hostAlert(raw: String): PushMessage? {
      if (!raw.trimStart().startsWith("{")) return null
      val o = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: return null
      if (o.optString("type") != "caduceus.alert") return null
      val text = o.optString("text").trim().ifEmpty { return null }
      val profile = o.optString("profile").trim().takeIf { Regex("[a-z0-9]+").matches(it) } ?: "default"
      return PushMessage(null, text, null, profile)
    }
  }
}

/** Where Hermes should post: the ntfy server and topic of a UnifiedPush endpoint (`https://ntfy.sh/upAbc…?up=1`). */
data class NtfyTarget(val server: String, val topic: String) {
  companion object {
    fun from(endpoint: String): NtfyTarget? {
      val u = endpoint.toHttpUrlOrNull() ?: return null
      val topic = u.pathSegments.lastOrNull()?.takeIf { it.isNotEmpty() } ?: return null
      val base = u.newBuilder().query(null).fragment(null).encodedPath("/").build().toString().removeSuffix("/")
      val prefix = u.pathSegments.dropLast(1).filter { it.isNotEmpty() }.joinToString("/")
      return NtfyTarget(if (prefix.isEmpty()) base else "$base/$prefix", topic)
    }
  }
}
