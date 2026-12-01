package com.jeiel85.caduceus.push

import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.store.BotNames
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.OpenChat
import kotlinx.coroutines.flow.StateFlow

/**
 * What the phone does with a [HookEvent] Hermes sent through ntfy (docs/DECISIONS.md D-018): while the
 * app is closed, a finished answer and an approval or question waiting for the user become
 * notifications that open that bot's conversation. Nothing is shown while the app is in front (the
 * chat on screen has it), and nothing for sessions the app does not own (Telegram, cron).
 */
class HookAlerts(
  /** The "chat alerts" switch is on. */
  private val wanted: () -> Boolean,
  private val foreground: StateFlow<Boolean>,
  /** The server events are taken to come from: the active one (an event does not name its server). */
  private val server: () -> ServerConfig?,
  private val names: BotNames,
  private val notifier: ActivityNotifier,
  /** Reads the answer in the background and replaces the first notification with it. */
  private val fillReply: (server: ServerConfig, event: HookEvent, bot: String) -> Unit,
  /** The "Tasks" alert switch is on (D-022). */
  private val wantsTasks: () -> Boolean = { true },
  /** Reads the kanban card a hook named and shows it ([com.jeiel85.caduceus.ui.notify.ActivityNotifier.task]). */
  private val fillTask: (server: ServerConfig, event: HookEvent) -> Unit = { _, _ -> },
  private val now: () -> Long = System::currentTimeMillis,
) {
  private val seen = HashMap<String, Long>()

  fun handle(e: HookEvent) {
    if (!wanted() || !e.ours || !e.finished || foreground.value) return
    val server = server() ?: return
    if (e.isTask) {
      // The card's text is not in the event; the worker reads it, so a repeat within a minute is dropped here.
      if (wantsTasks() && claim("task/${e.kind}/${e.taskId}", DONE_WINDOW_MS)) fillTask(server, e)
      return
    }
    val bot = names.label(server.id, e.profile)
    val open = OpenChat(server.id, e.sessionId, e.profile, bot)
    when (e.kind) {
      HookEvent.Kind.DONE -> {
        // Hermes ends a turn once per delegated agent too: one alert per chat within a few seconds.
        if (!claim("done/" + e.sessionId, DONE_WINDOW_MS)) return
        notifier.hookDone(open, bot, e.failed)
        fillReply(server, e, bot)
      }
      HookEvent.Kind.TASK_DONE, HookEvent.Kind.TASK_BLOCKED -> Unit
      HookEvent.Kind.APPROVAL, HookEvent.Kind.CLARIFY -> {
        if (e.requestId.isNotEmpty() && !claim("request/" + e.requestId, REQUEST_WINDOW_MS)) return
        notifier.inputNeeded(open, bot, e.kind == HookEvent.Kind.CLARIFY, e.prompt, e.requestId)
      }
    }
  }

  /** True if [key] was not seen within [windowMs]; then it is marked as seen now. */
  @Synchronized private fun claim(key: String, windowMs: Long): Boolean {
    val t = now()
    seen.values.removeAll { t - it > REQUEST_WINDOW_MS }
    val last = seen[key]
    if (last != null && t - last in 0 until windowMs) return false
    seen[key] = t
    return true
  }

  private companion object {
    const val DONE_WINDOW_MS = 15_000L
    const val REQUEST_WINDOW_MS = 10 * 60_000L
  }
}
