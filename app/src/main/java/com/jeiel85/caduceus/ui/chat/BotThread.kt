package com.jeiel85.caduceus.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.model.StoredMessage
import com.jeiel85.caduceus.data.net.ReplyFormat
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.watch.CronWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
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

  /** How long an open conversation waits before looking for arrivals again: [pollMs], doubled per failed look in a row, up to five minutes. */
  fun pollDelay(pollMs: Long, failures: Int): Long = (pollMs shl failures.coerceIn(0, 4)).coerceAtMost(maxOf(pollMs, 300_000L))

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

  /**
   * A session as the timeline shows it; null when nothing is left to show (a silent cron run). It is
   * placed by its latest activity, the order older sessions are paged in, so a page never lands among
   * blocks already shown and a long Telegram chat sits where it was last written to.
   */
  fun block(s: SessionSummary, msgs: List<StoredMessage>): ThreadBlock? {
    val at = s.lastActiveEpochSec
    return when (s.source) {
      "cron" -> cronMessages(msgs).takeIf { it.isNotEmpty() }?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.CRON, cronName(s.title), it) }
      "telegram" -> msgs.takeIf { it.isNotEmpty() }?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.TELEGRAM, s.title, it) }
      "kanban" -> msgs.takeIf { it.isNotEmpty() }?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.TASK, s.title, it) }
      else -> msgs.takeIf { it.isNotEmpty() }?.let { ThreadBlock("s-" + s.key, at, ThreadBlock.Kind.CHAT, s.title, it) }
    }
  }

  /**
   * What a cron session shows. Its first message is Hermes' scheduling prompt, not something the user
   * said; the run's answer follows (a silent one is left out). A run the user replied to here goes
   * on as a conversation (the app continues it, [target]): everything after the answer is kept.
   */
  fun cronMessages(msgs: List<StoredMessage>): List<StoredMessage> {
    val prompt = msgs.indexOfFirst { it.role == Role.USER }
    val firstAnswer = msgs.indexOfFirst { it.role == Role.ASSISTANT }
    val afterPrompt = if (prompt in 0 until (if (firstAnswer < 0) msgs.size else firstAnswer)) msgs.drop(prompt + 1) else msgs
    val replied = afterPrompt.indexOfFirst { it.role == Role.USER }
    if (replied < 0) return listOfNotNull(afterPrompt.lastOrNull { it.role == Role.ASSISTANT }?.takeUnless { CronWatch.isSilence(it.text) })
    // The run's own answer: its last message before the user's reply (tool narration before it is not kept).
    val answer = afterPrompt.take(replied).lastOrNull { it.role == Role.ASSISTANT }?.takeUnless { CronWatch.isSilence(it.text) }
    return listOfNotNull(answer) + afterPrompt.drop(replied)
  }

  /** How many of [b]'s first messages are a cron run's report (framed as one); the rest is conversation. */
  fun reportCount(b: ThreadBlock): Int =
    if (b.kind != ThreadBlock.Kind.CRON) 0 else b.messages.indexOfFirst { it.role == Role.USER }.let { if (it < 0) b.messages.size else it }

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

  /** What a session looked like when last listed; a different mark means it has new messages. */
  data class Mark(val messages: Int, val lastActive: Double)

  fun mark(s: SessionSummary) = Mark(s.messageCount, s.lastActiveEpochSec)

  /**
   * The sessions of a fresh first [page] that arrived while the conversation is open: ones never
   * listed before, and earlier arrivals ([arrived]) that changed since (a run still writing). [skip]
   * holds the sessions the live chat below writes. Sessions already shown as history stay where they are.
   */
  fun arrivals(page: List<SessionSummary>, seen: Map<String, Mark>, arrived: Set<String>, skip: Set<String>): List<SessionSummary> =
    page.filter { it.id !in skip && (it.id !in seen || (it.id in arrived && seen[it.id] != mark(it))) }

  /** The live chat's rows for an arrived block; `#` cannot appear in a session id, so a key never matches another block's. */
  fun arrivalRows(b: ThreadBlock): List<ChatMessage> {
    val report = reportCount(b)
    return b.messages.mapIndexed { i, m ->
      val (quote, words) = if (m.role == Role.USER) ReplyFormat.parse(m.text) else null to m.text
      ChatMessage("x-${b.key}#$i", m.role, words, reply = quote, cronReport = i < report && m.role == Role.ASSISTANT)
    }
  }

  /** Each block's first row key → the block, so the chat labels where an arrival starts. */
  fun arrivalLabels(blocks: List<ThreadBlock>): Map<String, ThreadBlock> =
    blocks.filter { it.messages.isNotEmpty() }.associateBy { "x-${it.key}#0" }

  /**
   * [messages] with [blocks] placed in: a block already there is updated where it is, a new one goes
   * at the end, after whatever was said before it arrived (as a new message lands in Telegram).
   */
  fun placeArrivals(messages: List<ChatMessage>, blocks: List<ThreadBlock>): List<ChatMessage> =
    blocks.fold(messages) { out, b ->
      val prefix = "x-${b.key}#"
      val at = out.indexOfFirst { it.key.startsWith(prefix) }
      if (at < 0) out + arrivalRows(b) else out.take(at) + arrivalRows(b) + out.drop(at).filterNot { it.key.startsWith(prefix) }
    }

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
      // A kanban worker's run is the Tasks tab's news (its own badge and alerts), not this conversation's.
      val unread = own.count { it.source != "telegram" && it.source != "kanban" && it.lastActiveEpochSec > s } + mine.count { it.atMs / 1000.0 > s }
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
  /** What reached the bot while the conversation is open (a cron result, a task run, a host alert), in arrival order: shown below, in the live chat. */
  val arrivals: List<ThreadBlock> = emptyList(),
  val hasOlder: Boolean = false,
  val loadingOlder: Boolean = false,
  val error: String? = null,
)

/**
 * The older part of one bot's conversation on one server: its stored sessions, newest first in
 * pages of [PAGE], turned into [ThreadBlock]s and merged with that bot's host alerts from that
 * server. The session being continued is left out; its live [ChatViewModel] shows it below.
 *
 * While the conversation is open and the app is in front, the newest page is read again every
 * [pollMs] and at once whenever an alert is recorded (an ntfy push, a cron alert): sessions and host
 * alerts that appear meanwhile become [ThreadState.arrivals], which the live chat shows at its end.
 * Hermes sends no event when another session of the bot gets a message, so this is how a cron
 * result or a task run shows up without leaving and opening the conversation again.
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
  /** The app is in front; nothing is polled while it is not. */
  private val foreground: StateFlow<Boolean> = MutableStateFlow(true),
  private val pollMs: Long = 20_000L,
) : ViewModel() {
  private val _state = MutableStateFlow(ThreadState())
  val state: StateFlow<ThreadState> = _state.asStateFlow()
  private val loaded = mutableListOf<ThreadBlock>()
  private var offset = 0
  private var total: Int? = null
  /** All older sessions are loaded, so every alert has its place. */
  private var complete = false
  /** Alerts from this moment on arrive in the live chat; older ones are history. */
  private val openedAtMs = (now() * 1000).toLong()
  /** Every session listed so far, as it was then. */
  private val seen = mutableMapOf<String, BotThread.Mark>()
  /** Sessions that appeared while open (shown or not yet: a cron run with no answer yet) → when first noticed and its block. */
  private val arrived = linkedMapOf<String, Pair<Long, ThreadBlock?>>()
  /** Sessions the live chat writes: never shown as arrivals. */
  private val live = mutableSetOf<String>()
  private val nudge = Channel<Unit>(Channel.CONFLATED)

  init {
    viewModelScope.launch {
      firstPage()
      watchForArrivals()
    }
    // An alert that arrives while the conversation is open joins it at once, and may announce a new session.
    viewModelScope.launch { alerts.collect { if (_state.value.resolved) remerge(); nudge.trySend(Unit) } }
  }

  /** The stored session the live chat continues or created (it may change when Hermes splits a long one). */
  fun live(storedId: String?) {
    storedId?.let { live += it }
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
    target?.let { live += it.id }
    page.items.forEach { seen[it.id] = BotThread.mark(it) }
    _state.update { it.copy(resolved = true, targetId = target?.id, targetIsCron = target?.source == "cron") }
    total = page.total
    absorb(page.items.filterNot { it.id == target?.id }, page.items.size)
  }

  private suspend fun watchForArrivals() {
    var failures = 0
    while (true) {
      // A server that keeps failing is asked less often; an alert (the nudge) still looks at once.
      withTimeoutOrNull(BotThread.pollDelay(pollMs, failures)) { nudge.receive() }
      foreground.first { it }
      failures = try { checkArrivals(); 0 } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failures + 1 }
    }
  }

  private suspend fun checkArrivals() {
    val api = connection.api?.takeIf { (connection.state.value as? LinkState.Online)?.server?.id == serverId } ?: return
    val page = withContext(Dispatchers.IO) { api.sessions(profile, PAGE) }
    val found = BotThread.arrivals(page.items, seen, arrived.keys, live)
    if (found.isEmpty()) return
    val nowMs = (now() * 1000).toLong()
    val read = withContext(Dispatchers.IO) {
      found.map { s -> async { s to runCatching { api.sessionMessages(s.id, s.profile ?: profile) } } }.awaitAll()
    }
    // A session is marked seen only once its messages were read, so a failed read is tried again next time.
    read.forEach { (s, msgs) ->
      msgs.onSuccess { m ->
        seen[s.id] = BotThread.mark(s)
        arrived[s.id] = (arrived[s.id]?.first ?: nowMs) to (BotThread.block(s, m) ?: arrived[s.id]?.second)
      }
    }
    remerge()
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
          page.items.forEach { seen.putIfAbsent(it.id, BotThread.mark(it)) }
          absorb(page.items.filterNot { it.id == _state.value.targetId || it.id in arrived || it.id in live }, page.items.size)
        }
        .onFailure { e -> _state.update { it.copy(loadingOlder = false, error = e.message) } }
    }
  }

  private suspend fun absorb(sessions: List<SessionSummary>, rows: Int) {
    val api = connection.api
    val blocks = if (api == null) emptyList() else withContext(Dispatchers.IO) {
      sessions.map { s ->
        async { runCatching { BotThread.block(s, api.sessionMessages(s.id, s.profile ?: profile)) }.getOrNull() }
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
    val (later, before) = BotThread.alertsOf(alerts.value, serverId, profile).partition { it.atMs >= openedAtMs }
    val sessions = arrived.values.mapNotNull { (at, b) -> b?.let { at to it } }
    val arrivals = (sessions + later.map { it.atMs to BotThread.alertBlock(it) }).sortedBy { it.first }.map { it.second }
    _state.update { it.copy(blocks = BotThread.merge(loaded.distinctBy { b -> b.key }, before, complete), arrivals = arrivals) }
  }

  private companion object {
    const val PAGE = 8
  }
}
