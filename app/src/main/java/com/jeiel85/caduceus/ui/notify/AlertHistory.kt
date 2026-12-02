package com.jeiel85.caduceus.ui.notify

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * One "the agent finished" alert kept for the notification center: a finished reply, a cron run
 * found by the background check, or an ntfy message. Recorded even when Android notifications are
 * off, so nothing is lost by turning them off or swiping one away.
 */
data class AlertEntry(
  val id: String,
  val kind: String,
  val title: String,
  val body: String,
  /** Where it came from (server · profile, or the chat title); may be empty. */
  val source: String,
  val atMs: Long,
  val failed: Boolean = false,
  val serverId: String? = null,
  val sessionId: String? = null,
  val profile: String? = null,
  val chatTitle: String = "",
  /** A kanban card the alert is about (D-022); tapping opens the card. */
  val taskId: String? = null,
) {
  /** What to open: the card, else the bot's conversation, else the stored session, when the alert knows one. */
  fun openChat(): OpenChat? =
    if (serverId != null && (taskId != null || sessionId != null || profile != null)) OpenChat(serverId, sessionId, profile, chatTitle, taskId) else null

  companion object {
    const val KIND_REPLY = "reply"
    const val KIND_CRON = "cron"
    const val KIND_PUSH = "push"
    /** A host alert sent around Hermes (alert log or ntfy, D-015). */
    const val KIND_ALERT = "alert"
    /** A kanban card a bot finished, asked about or stopped (D-022). */
    const val KIND_TASK = "task"
  }
}

/**
 * Pure list rules, unit-tested on the JVM: newest first, the last [KEEP_MS] only, at most
 * [MAX_ENTRIES], long text cut at [MAX_BODY]. Unreadable rows are skipped, never the whole list.
 */
object AlertHistoryLog {
  const val KEEP_MS = 30L * 24 * 3600 * 1000
  const val MAX_ENTRIES = 200
  const val MAX_BODY = 4_000

  fun add(entries: List<AlertEntry>, entry: AlertEntry, nowMs: Long): List<AlertEntry> =
    prune(entries.filter { it.id != entry.id } + entry.copy(body = entry.body.take(MAX_BODY)), nowMs)

  /** A clock set back keeps entries "from the future" rather than dropping them. */
  fun prune(entries: List<AlertEntry>, nowMs: Long): List<AlertEntry> =
    entries.filter { nowMs - it.atMs < KEEP_MS }.sortedByDescending { it.atMs }.take(MAX_ENTRIES)

  fun unreadCount(entries: List<AlertEntry>, lastSeenMs: Long): Int = entries.count { it.atMs > lastSeenMs }

  fun parse(json: String?): List<AlertEntry> {
    val arr = try { JSONArray(json ?: "[]") } catch (_: Exception) { return emptyList() }
    return (0 until arr.length()).mapNotNull { i ->
      val o = arr.optJSONObject(i) ?: return@mapNotNull null
      val id = o.optString("id"); val title = o.optString("title")
      if (id.isEmpty() || title.isEmpty() || !o.has("at")) return@mapNotNull null
      AlertEntry(
        id = id, kind = o.optString("kind"), title = title, body = o.optString("body"), source = o.optString("src"),
        atMs = o.optLong("at"), failed = o.optBoolean("failed"),
        serverId = o.optString("server").ifEmpty { null }, sessionId = o.optString("session").ifEmpty { null },
        profile = o.optString("profile").ifEmpty { null }, chatTitle = o.optString("chat"),
        taskId = o.optString("task").ifEmpty { null },
      )
    }
  }

  fun serialize(entries: List<AlertEntry>): String = JSONArray().apply {
    entries.forEach { e ->
      put(
        JSONObject().put("id", e.id).put("kind", e.kind).put("title", e.title).put("body", e.body).put("src", e.source)
          .put("at", e.atMs).put("failed", e.failed).put("server", e.serverId ?: "").put("session", e.sessionId ?: "")
          .put("profile", e.profile ?: "").put("chat", e.chatTitle).put("task", e.taskId ?: ""),
      )
    }
  }.toString()
}

/**
 * The notification center's store: kept only on this phone (SharedPreferences, never sent anywhere).
 * The background check, the push receiver and the screen share one process, so one in-memory copy
 * behind [StateFlow]s keeps an open notification center live.
 */
class AlertHistory(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
  private val _entries = MutableStateFlow(AlertHistoryLog.parse(prefs.getString(KEY_ENTRIES, null)))
  val entries: StateFlow<List<AlertEntry>> = _entries.asStateFlow()

  private val _lastSeenMs = MutableStateFlow(prefs.getLong(KEY_LAST_SEEN, 0L))
  val lastSeenMs: StateFlow<Long> = _lastSeenMs.asStateFlow()

  // Expired alerts leave the disk too, not only the list on screen (the 30 days the center and the privacy policy state).
  init { pruneExpired() }

  /** Drops what aged out, on disk as well. Also run when the center is opened, for a process that lives long. */
  @Synchronized fun pruneExpired() {
    val kept = AlertHistoryLog.prune(_entries.value, now())
    if (kept != _entries.value) save(kept)
  }

  @Synchronized fun record(entry: AlertEntry) = save(AlertHistoryLog.add(_entries.value, entry, now()))

  @Synchronized fun remove(id: String) = save(_entries.value.filter { it.id != id })

  @Synchronized fun clear() = save(emptyList())

  /** A saved server was removed: its alerts go too (they could no longer open anything). ntfy alerts with no server stay. */
  @Synchronized fun forgetServer(serverId: String) {
    val kept = _entries.value.filter { it.serverId != serverId }
    if (kept.size != _entries.value.size) save(kept)
  }

  /** Everything recorded so far counts as seen (the center was opened or left). */
  @Synchronized fun markAllRead() {
    pruneExpired()
    val seen = maxOf(now(), _entries.value.maxOfOrNull { it.atMs } ?: 0L)
    _lastSeenMs.value = seen
    prefs.edit().putLong(KEY_LAST_SEEN, seen).apply()
  }

  private fun save(next: List<AlertEntry>) {
    _entries.value = next
    prefs.edit().putString(KEY_ENTRIES, AlertHistoryLog.serialize(next)).apply()
  }

  private companion object {
    const val KEY_ENTRIES = "entries"
    const val KEY_LAST_SEEN = "last_seen"
  }
}
