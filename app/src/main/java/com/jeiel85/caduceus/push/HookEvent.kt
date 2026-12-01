package com.jeiel85.caduceus.push

import org.json.JSONObject

/**
 * One Hermes lifecycle event that reached the phone through ntfy (docs/DECISIONS.md D-018): the JSON
 * the server's shell hook (hermes-setting `caduceus-chat-alert.py`, fed by Hermes v0.23.4
 * `agent/shell_hooks.py`) posts to the phone's topic:
 *
 * `{"hook_event_name":"on_session_end","profile":"writer","session_id":"…","extra":{"platform":"tui","completed":true,"failed":false}}`
 *
 * Measured on hermes-a1: an app (`/api/ws`) turn ends with `platform` "tui"; a dropped connection fires the
 * same event again with `completed` false and `interrupted` true. The hook sends no text at all.
 */
data class HookEvent(
  val kind: Kind,
  val profile: String,
  /** The stored session the event belongs to; opening it resumes it (and shows an open approval). */
  val sessionId: String,
  val platform: String,
  /** The approval's command or the question text, already redacted by the server; empty for [Kind.DONE]. */
  val prompt: String = "",
  /** [Kind.DONE]: the turn ran to its end. False for the second event a lost connection fires. */
  val completed: Boolean = true,
  /** [Kind.DONE]: the turn ended in an error. */
  val failed: Boolean = false,
  /** [Kind.DONE]: the user stopped it, so nothing is to be told. */
  val interrupted: Boolean = false,
  /** Identifies one approval or question, so a repeated delivery is shown once. */
  val requestId: String = "",
  /** [Kind.TASK_DONE]/[Kind.TASK_BLOCKED]: the kanban card (D-022). */
  val taskId: String = "",
  /** The kanban board the card is on; empty means the server's current one. */
  val board: String = "",
) {
  /**
   * TASK_DONE / TASK_BLOCKED: Hermes' `kanban_task_completed` / `kanban_task_blocked` hooks, which the
   * server script passes on as `{"hook_event_name","profile","task_id","board"}` without the summary or
   * the question (the app reads those from the server).
   */
  enum class Kind { DONE, APPROVAL, CLARIFY, TASK_DONE, TASK_BLOCKED }

  val isTask: Boolean get() = kind == Kind.TASK_DONE || kind == Kind.TASK_BLOCKED

  /** Whether the turn is one to announce: it ran to its end and the user did not stop it. */
  val finished: Boolean get() = kind != Kind.DONE || (completed && !interrupted)

  /**
   * Whether the app can act on it. A finished turn counts only when it ran in the app ("tui", the
   * measured value); a Telegram chat or a cron run is not one the app can answer or continue. A waiting
   * approval or question is kept for any platform that is not a known other one: its `platform` was not
   * measured on the server (it defaults to "cli" there), and an event without a session cannot be opened.
   */
  val ours: Boolean get() = if (isTask) taskId.isNotEmpty() else sessionId.isNotEmpty() && when (kind) {
    Kind.DONE -> platform.lowercase() == APP_PLATFORM
    else -> platform.lowercase() !in OTHER_PLATFORMS
  }

  companion object {
    /** `extra.platform` of the dashboard WebSocket sessions the app starts (tui_gateway). */
    const val APP_PLATFORM = "tui"

    /** Gateway chat platforms and non-chat runs whose sessions the app does not own. */
    private val OTHER_PLATFORMS = setOf(
      "telegram", "cron", "discord", "slack", "whatsapp", "signal", "email", "sms", "matrix", "mattermost", "ntfy",
      "api_server", "webhook", "teams", "line", "irc", "feishu", "dingtalk", "wecom", "weixin", "qqbot", "bluebubbles",
      "google_chat", "simplex", "photon", "raft", "a2a", "kanban",
    )

    /**
     * Whether [raw] is a hook event at all (a JSON object with `hook_event_name`), handled or not. One
     * this version does not know (a newer server script) is dropped, never shown as raw JSON.
     */
    fun isHookJson(raw: String): Boolean {
      if (!raw.trimStart().startsWith("{")) return false
      return runCatching { JSONObject(raw).has("hook_event_name") }.getOrDefault(false)
    }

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
          completed = extra.optBoolean("completed"), failed = extra.optBoolean("failed"), interrupted = extra.optBoolean("interrupted"),
          requestId = extra.optString("turn_id"),
        )
        "on_human_input_request" -> {
          val kind = when (extra.optString("kind")) { "approval" -> Kind.APPROVAL; "clarify" -> Kind.CLARIFY; else -> return null }
          HookEvent(kind, profile, session, platform, prompt = extra.optString("prompt").trim(), requestId = extra.optString("request_id"))
        }
        "kanban_task_completed", "kanban_task_blocked" -> HookEvent(
          if (o.optString("hook_event_name") == "kanban_task_completed") Kind.TASK_DONE else Kind.TASK_BLOCKED,
          profile, session, platform = "kanban", taskId = o.optString("task_id").trim(), board = o.optString("board").trim(),
        )
        else -> null
      }
    }
  }
}
