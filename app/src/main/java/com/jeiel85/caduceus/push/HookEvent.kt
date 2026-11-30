package com.jeiel85.caduceus.push

import org.json.JSONObject

/**
 * One Hermes lifecycle event that reached the phone through ntfy (docs/DECISIONS.md D-018): the body
 * of a `hooks.outbound` webhook (agent/outbound_webhooks.py `_serialize_payload`, v0.23.4):
 *
 * `{"hook_event_name":"on_session_end","profile":"writer","session_id":"…","extra":{…,"platform":"tui"}}`
 */
data class HookEvent(
  val kind: Kind,
  val profile: String,
  /** The stored session the event belongs to; opening it resumes it (and shows an open approval). */
  val sessionId: String,
  val platform: String,
  /** The approval's command or the question text, already redacted by the server; empty for [Kind.DONE]. */
  val prompt: String = "",
  /** [Kind.DONE]: the turn ended in an error. */
  val failed: Boolean = false,
  /** [Kind.DONE]: the user stopped it, so nothing is to be told. */
  val interrupted: Boolean = false,
  /** Identifies one approval or question, so a repeated delivery is shown once. */
  val requestId: String = "",
) {
  enum class Kind { DONE, APPROVAL, CLARIFY }

  /**
   * Whether the app can act on it. A turn that ended in a Telegram chat or a cron run is not one the
   * app can answer or continue, so its event is dropped; an unknown platform name is kept (the app's
   * own sessions are not named in any Hermes documentation).
   */
  val ours: Boolean get() = sessionId.isNotEmpty() && platform.lowercase() !in OTHER_PLATFORMS

  companion object {
    /** Gateway chat platforms and non-chat runs whose sessions the app does not own. */
    private val OTHER_PLATFORMS = setOf(
      "telegram", "cron", "discord", "slack", "whatsapp", "signal", "email", "sms", "matrix", "mattermost", "ntfy",
      "api_server", "webhook", "teams", "line", "irc", "feishu", "dingtalk", "wecom", "weixin", "qqbot", "bluebubbles",
      "google_chat", "simplex", "photon", "raft", "a2a", "kanban",
    )

    /** Null for anything that is not a hook event the app handles (cron text, host alerts, other events). */
    fun parse(raw: String): HookEvent? {
      if (!raw.trimStart().startsWith("{")) return null
      val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
      val extra = o.optJSONObject("extra") ?: JSONObject()
      val profile = o.optString("profile").trim().ifEmpty { "default" }
      val session = o.optString("session_id").trim()
      val platform = extra.optString("platform").trim()
      return when (o.optString("hook_event_name")) {
        "on_session_end" -> HookEvent(
          Kind.DONE, profile, session, platform,
          failed = extra.optBoolean("failed"), interrupted = extra.optBoolean("interrupted"),
          requestId = extra.optString("turn_id"),
        )
        "on_human_input_request" -> {
          val kind = when (extra.optString("kind")) { "approval" -> Kind.APPROVAL; "clarify" -> Kind.CLARIFY; else -> return null }
          HookEvent(kind, profile, session, platform, prompt = extra.optString("prompt").trim(), requestId = extra.optString("request_id"))
        }
        else -> null
      }
    }
  }
}
