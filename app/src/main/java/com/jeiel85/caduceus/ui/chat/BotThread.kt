package com.jeiel85.caduceus.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.model.StoredMessage
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.watch.CronWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.jeiel85.caduceus.data.LinkState
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One piece of a bot's conversation older than the session being continued (docs/DECISIONS.md
 * D-016): a stored session (a cron run shows only its answer), or a host alert kept on the phone.
 */
data class ThreadBlock(val key: String, val atEpochSec: Double, val kind: Kind, val label: String, val messages: List<StoredMessage>) {
  enum class Kind { CRON, TELEGRAM, CHAT, ALERT, TASK }
}

/** A bot (profile) in the chat list, Telegram style: its latest activity and what is new since it was last opened. */
data class BotRow(val profile: Profile, val preview: String, val atEpochSec: Double, val unread: Int, val cron: Boolean = false)

/** Pure rules of the per-bot conversation, unit-tested on the JVM. */
object BotThread {
  /** A conversation idle longer than this is not continued: the next message starts a new one. */
  const val CONTINUE_WINDOW_SEC = 12 * 3600.0

  /**
   * Sources whose sessions are never continued here. `kanban`: a card's worker run; Hermes'
   * `session.resume` refuses it (error 4132, hermes_cli/kanban_resume_guard.py) so the dispatcher
   * stays its only writer. It is answered from the Tasks tab instead.
   */
  val NOT_CONTINUED = setOf("telegram", "kanban")

  /**
   * Where a message typed in the bot's conversation goes: its newest session active within
   * [CONTINUE_WINDOW_SEC], so a reply to a cron result is read with that run's context. Telegram
   * chats are left to the Telegram gateway, which owns them, and a kanban worker's run to the board's
   * dispatcher: Hermes refuses to resume it ([NOT_CONTINUED]). Null = start a new session.
   */
  fun target(sessions: List<SessionSummary>, nowSec: Double): SessionSummary? =
    sessions.filter { it.source !in NOT_CONTINUED }.maxByOrNull { it.lastActiveEpochSec }
      ?.takeIf { nowSec - it.lastActiveEpochSec <= CONTINUE_WINDOW_SEC }

  /** A session as the timeline shows it; null when nothing is left to show (a silent cron run). */
  fun block(s: SessionSummary, msgs: List<StoredMessage>): ThreadBlock? {
    val at = s.startedAtEpochSec
    return when (s.source) {
      // The prompt is Hermes' scheduling instructions, not something the user said: the answer only.
      "cron" -> msgs.lastOrNull { it.role == Role.ASSISTANT }?.takeUnless { CronWatch.isSilence(it.text) }
        ?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.CRON, cronName(s.title), listOf(it)) }
      "telegram" -> msgs.takeIf { it.isNotEmpty() }?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.TELEGRAM, s.title, it) }
      "kanban" -> msgs.takeIf { it.isNotEmpty() }?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.TASK, s.title, it) }
      else -> msgs.takeIf { it.isNotEmpty() }?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.CHAT, s.title, it) }
    }
  }

  /** The host alerts of [profile]'s bot on [serverId] (two servers may both have a "default"). */
  fun alertsOf(alerts: List<AlertEntry>, serverId: String, profile: String): List<AlertEntry> =
    alerts.filter { it.kind == AlertEntry.KIND_ALERT && it.serverId == serverId && it.profile == profile }

  fun alertBlock(a: AlertEntry): ThreadBlock =
    ThreadBlock("a-" + a.id, a.atMs / 1000.0, ThreadBlock.Kind.ALERT, "", listOf(StoredMessage(Role.ASSISTANT, a.body, a.atMs / 1000.0)))

  /** Hermes titles a cron session "<job> · Nov 30 07:31"; the job name is enough next to its time. */
  fun cronName(title: String) = title.substringBeforeLast(" · ").ifEmpty { title }

  /**
   * [sessions] blocks plus the bot's [alerts], oldest first. While older sessions remain to load
   * ([complete] false), alerts older than the oldest loaded session wait for them.
   */
  fun merge(sessions: List<ThreadBlock>, alerts: List<AlertEntry>, complete: Boolean): List<ThreadBlock> {
    val floor = if (complete) Double.NEGATIVE_INFINITY else sessions.minOfOrNull { it.atEpochSec } ?: Double.NEGATIVE_INFINITY
    val a = alerts.map(::alertBlock).filter { it.atEpochSec >= floor }
    return (sessions + a).sortedBy { it.atEpochSec }
  }

  /** What the list shows under a session: a cron run by its job name (its preview is Hermes' prompt). */
  fun preview(s: SessionSummary): String =
    if (s.source == "cron") cronName(s.title) else s.preview.ifEmpty { s.title }

  /**
   * One row per bot, the most recently active first. [seen] is when the bot's conversation was last
   * opened (epoch seconds); Telegram chats are the user's own and never count as unread.
   */
  fun rows(profiles: List<Profile>, sessions: List<SessionSummary>, alerts: List<AlertEntry>, seen: (String) -> Double): List<BotRow> =
    profiles.map { p ->
      val own = sessions.filter { (it.profile ?: "default") == p.name }
      val mine = alerts.filter { it.kind == AlertEntry.KIND_ALERT && it.profile == p.name }
      val lastSession = own.maxByOrNull { it.lastActiveEpochSec }
      val lastAlert = mine.maxByOrNull { it.atMs }
      val alertAt = (lastAlert?.atMs ?: 0L) / 1000.0
      val s = seen(p.name)
      val unread = own.count { it.source != "telegram" && it.lastActiveEpochSec > s } + mine.count { it.atMs / 1000.0 > s }
      if (lastAlert != null && alertAt > (lastSession?.lastActiveEpochSec ?: 0.0)) {
        BotRow(p, lastAlert.body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(), alertAt, unread)
      } else {
        BotRow(p, lastSession?.let(::preview) ?: p.description, lastSession?.lastActiveEpochSec ?: 0.0, unread, cron = lastSession?.source == "cron")
      }
    }.sortedWith(compareByDescending<BotRow> { it.atEpochSec }.thenByDescending { it.profile.isDefault })
}

data class ThreadState(
  /** True once the session to continue is known ([targetId] null = a new one). */
  val resolved: Boolean = false,
  val targetId: String? = null,
  val targetIsCron: Boolean = false,
  val blocks: List<ThreadBlock> = emptyList(),
  val hasOlder: Boolean = false,
  val loadingOlder: Boolean = false,
  val error: String? = null,
)

/**
 * The older part of one bot's conversation on one server: its stored sessions, newest first in
 * pages of [PAGE], turned into [ThreadBlock]s and merged with that bot's host alerts from that
 * server, including alerts recorded while the conversation is open. The session being continued is
 * left out; its live [ChatViewModel] shows it below.
 */
class ThreadViewModel(
  private val connection: Connection,
  private val serverId: String,
  private val profile: String,
  private val alerts: StateFlow<List<AlertEntry>>,
  /** A new conversation was asked for: nothing is continued, every session is history. */
  private val fresh: Boolean = false,
  private val now: () -> Double = { System.currentTimeMillis() / 1000.0 },
  /** How long to wait for this server's link before showing what is known. */
  private val linkWaitMs: Long = 20_000L,
) : ViewModel() {
  private val _state = MutableStateFlow(ThreadState())
  val state: StateFlow<ThreadState> = _state.asStateFlow()
  private val loaded = mutableListOf<ThreadBlock>()
  private var offset = 0
  private var total: Int? = null
  /** All older sessions are loaded, so every alert has its place. */
  private var complete = false

  init {
    viewModelScope.launch { firstPage() }
    // An alert that arrives while the conversation is open joins it at once.
    viewModelScope.launch { alerts.collect { if (_state.value.resolved) remerge() } }
  }

  private suspend fun firstPage() {
    // A tapped notification may arrive while the app is still signing in (or switching to this
    // bot's server): wait for that link, so the run it announced is continued, not a new chat.
    withTimeoutOrNull(linkWaitMs) { connection.state.first { it is LinkState.Online && it.server.id == serverId } }
    val api = connection.api?.takeIf { (connection.state.value as? LinkState.Online)?.server?.id == serverId }
    if (api == null) {
      // Offline: continue nothing; the chat below retries the connection itself.
      _state.value = ThreadState(resolved = true)
      remerge()
      return
    }
    val page = runCatching { withContext(Dispatchers.IO) { api.sessions(profile, PAGE) } }.getOrElse { e ->
      _state.value = ThreadState(resolved = true, error = e.message)
      remerge()
      return
    }
    val target = if (fresh) null else BotThread.target(page.items, now())
    _state.update { it.copy(resolved = true, targetId = target?.id, targetIsCron = target?.source == "cron") }
    total = page.total
    absorb(page.items.filterNot { it.id == target?.id }, page.items.size)
  }

  fun loadOlder() {
    val s = _state.value
    if (!s.hasOlder || s.loadingOlder) return
    _state.update { it.copy(loadingOlder = true) }
    viewModelScope.launch {
      val api = connection.api ?: return@launch _state.update { it.copy(loadingOlder = false) }
      runCatching { withContext(Dispatchers.IO) { api.sessions(profile, PAGE, offset = offset) } }
        .onSuccess { page ->
          if (page.items.isEmpty()) total = offset
          absorb(page.items.filterNot { it.id == _state.value.targetId }, page.items.size)
        }
        .onFailure { e -> _state.update { it.copy(loadingOlder = false, error = e.message) } }
    }
  }

  private suspend fun absorb(sessions: List<SessionSummary>, rows: Int) {
    val api = connection.api
    val blocks = if (api == null) emptyList() else withContext(Dispatchers.IO) {
      sessions.map { s ->
        async { runCatching { BotThread.block(s, api.sessionMessages(s.id, s.profile ?: profile, MESSAGES)) }.getOrNull() }
      }.awaitAll().filterNotNull()
    }
    offset += rows
    loaded += blocks
    val more = total?.let { offset < it } ?: (rows >= PAGE)
    complete = !more
    _state.update { it.copy(hasOlder = more, loadingOlder = false) }
    remerge()
  }

  private fun remerge() {
    val mine = BotThread.alertsOf(alerts.value, serverId, profile)
    _state.update { it.copy(blocks = BotThread.merge(loaded.distinctBy { b -> b.key }, mine, complete)) }
  }

  private companion object {
    const val PAGE = 8
    /** Messages read per older session: a long chat shows its end, as a scrolled-up Telegram chat would. */
    const val MESSAGES = 40
  }
}
