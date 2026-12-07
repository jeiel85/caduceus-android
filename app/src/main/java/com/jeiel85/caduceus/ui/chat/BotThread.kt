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
import com.jeiel85.caduceus.watch.AlertLog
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
  /** A cron run whose report is older than this is not continued, even with nothing after it. */
  const val CONTINUE_WINDOW_SEC = 12 * 3600.0

  /** How long an open conversation waits before looking for arrivals again: [pollMs], doubled per failed look in a row, up to five minutes. */
  fun pollDelay(pollMs: Long, failures: Int): Long = (pollMs shl failures.coerceIn(0, 4)).coerceAtMost(maxOf(pollMs, 300_000L))

  /**
   * Sources whose sessions are never continued here. `telegram`: the Telegram gateway owns the chat.
   * `kanban`: a card's worker run; Hermes' `session.resume` refuses it (error 4132,
   * hermes_cli/kanban_resume_guard.py) so the dispatcher stays its only writer; it is answered from the Tasks tab.
   */
  val NOT_CONTINUED = setOf("telegram", "kanban")

  /**
   * Sources of the conversations written here (Hermes stores a dashboard chat, this app's, as `tui`).
   * The bot's main conversation is the newest of them (docs/DECISIONS.md D-029).
   */
  val MAIN_SOURCES = setOf("tui")

  /** The bot's main conversation among [sessions]: the newest one written here, however old. */
  fun main(sessions: List<SessionSummary>): SessionSummary? =
    sessions.filter { it.source in MAIN_SOURCES && it.source !in NOT_CONTINUED }.maxByOrNull { it.lastActiveEpochSec }

  /**
   * Where a message typed in the bot's conversation goes (D-029, replacing D-016's "newest session
   * within 12 hours"). A cron run only when its report sits right above the message box: it is the
   * newest thing in [timeline] (every block shown: sessions of any source and host alerts), at most
   * [CONTINUE_WINDOW_SEC] old, and newer than [main]. A reply then has the run's context, as one under
   * a cron delivery does. Anything else goes to [main], the bot's ongoing conversation, as in Telegram;
   * null (no main conversation yet) starts one. [runs] are the sessions behind the timeline's blocks.
   */
  fun target(main: SessionSummary?, runs: List<SessionSummary>, timeline: List<ThreadBlock>, nowSec: Double): SessionSummary? {
    val last = timeline.maxByOrNull { it.atEpochSec }?.takeIf { it.kind == ThreadBlock.Kind.CRON }
    val run = last?.let { b -> runs.firstOrNull { "s-" + it.key == b.key } }
    return run?.takeIf {
      it.source == "cron" && nowSec - it.lastActiveEpochSec <= CONTINUE_WINDOW_SEC &&
        it.lastActiveEpochSec >= (main?.lastActiveEpochSec ?: Double.NEGATIVE_INFINITY)
    } ?: main
  }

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
   * What a cron session shows. Its first message is Hermes' scheduling prompt ([CronWatch.isCronPrompt]),
   * not something the user said; the run's answer follows (a silent one is left out). A run the user replied to here goes
   * on as a conversation (the app continues it, [target]): everything after the answer is kept.
   */
  fun cronMessages(msgs: List<StoredMessage>): List<StoredMessage> {
    val prompt = msgs.indexOfFirst { it.role == Role.USER }.takeIf { it >= 0 && CronWatch.isCronPrompt(msgs[it].text) } ?: -1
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

  fun alertBlock(a: AlertEntry): ThreadBlock = alertBlock("a-" + a.id, a.atMs / 1000.0, a.body)

  private fun alertBlock(key: String, atSec: Double, text: String) =
    ThreadBlock(key, atSec, ThreadBlock.Kind.ALERT, "", listOf(StoredMessage(Role.ASSISTANT, text, atSec)))

  /** A host alert as the server's alert log holds it ([AlertLog]); [key] names its file and place there. */
  data class LoggedAlert(val key: String, val atEpochSec: Double, val profile: String, val text: String)

  /** [entries] of the log file [file] that have a readable time; an untagged one is the default bot's. */
  fun logged(file: String, entries: List<AlertLog.Entry>): List<LoggedAlert> =
    entries.mapIndexedNotNull { i, e -> AlertLog.epochSec(e.stamp)?.let { LoggedAlert("l-$file#$i", it, e.profile ?: "default", e.text) } }

  /**
   * One host alert, from the server's log, the phone's history or both. [keys]: the log's key first,
   * then the phone's; a block already on screen under one of them keeps it ([block]).
   */
  data class HostAlert(val keys: List<String>, val atEpochSec: Double, val text: String) {
    fun block(key: String = keys.first()) = alertBlock(key, atEpochSec, text)
  }

  /**
   * The bot's host alerts, oldest first (D-029): everything its server's alert [log] holds, which is
   * every alert sent, with the time it was sent, plus the [phone]'s own alerts the log does not have
   * (the log was not read, or not that far back). A phone alert the log also holds is one alert, with
   * the log's time and text. The phone recorded it when it heard of it (an ntfy push, or the
   * 15-minute check up to a day later), never long before it was sent; ntfy may have shortened its text.
   */
  fun hostAlerts(log: List<LoggedAlert>, phone: List<AlertEntry>): List<HostAlert> {
    val left = log.sortedBy { it.atEpochSec }.toMutableList()
    val fromPhone = phone.sortedBy { it.atMs }.map { a ->
      val at = a.atMs / 1000.0
      val words = letters(a.body)
      val match = left.firstOrNull { l ->
        l.atEpochSec <= at + MATCH_AHEAD_SEC && l.atEpochSec >= at - MATCH_BEHIND_SEC &&
          letters(com.jeiel85.caduceus.ui.notify.ActivityNotifier.plainText(l.text)).let { it == words || (words.length >= 20 && it.startsWith(words)) }
      }
      if (match == null) HostAlert(listOf("a-" + a.id), at, a.body) else {
        left.remove(match)
        HostAlert(listOf(match.key, "a-" + a.id), match.atEpochSec, match.text)
      }
    }
    return (fromPhone + left.map { HostAlert(listOf(it.key), it.atEpochSec, it.text) }).sortedBy { it.atEpochSec }
  }

  /** What two copies of one alert share whatever the formatting: the phone keeps it as plain text (a link without its address), compared the same way. */
  private fun letters(s: String) = s.filter { it.isLetterOrDigit() }

  /** A log clock a little ahead of the phone's, and a phone that heard of the alert up to a day late. */
  private const val MATCH_AHEAD_SEC = 120.0
  private const val MATCH_BEHIND_SEC = 86_400.0

  /** Hermes titles a cron session "<job> · Nov 30 07:31"; the job name is enough next to its time. */
  fun cronName(title: String) = title.substringBeforeLast(" · ").ifEmpty { title }

  /**
   * [sessions] blocks plus the bot's [alerts], oldest first. While older sessions remain to load
   * ([complete] false), alerts older than the oldest loaded session wait for them.
   */
  fun merge(sessions: List<ThreadBlock>, alerts: List<ThreadBlock>, complete: Boolean): List<ThreadBlock> {
    val floor = if (complete) Double.NEGATIVE_INFINITY else sessions.minOfOrNull { it.atEpochSec } ?: Double.NEGATIVE_INFINITY
    val a = alerts.filter { it.atEpochSec >= floor }
    return (sessions + a).sortedBy { it.atEpochSec }
  }

  /**
   * Whether [atEpochSec] is later than the conversation the live chat continues ([liveSince]: its last
   * activity; null = none). Such a block is shown after that conversation's messages, not above them,
   * so the timeline stays in time order as in Telegram: an alert sent this morning sits below a chat
   * from two days ago, not above it (D-033).
   */
  fun afterLive(atEpochSec: Double, liveSince: Double?): Boolean = liveSince != null && atEpochSec > liveSince

  /** [timeline] (oldest first) split into what stays above the live chat and what goes below its messages ([afterLive]). */
  fun aroundLive(timeline: List<ThreadBlock>, liveSince: Double?): Pair<List<ThreadBlock>, List<ThreadBlock>> =
    timeline.partition { !afterLive(it.atEpochSec, liveSince) }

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
   *
   * [history] holds what came before the conversation was opened but after the continued session's
   * last activity (D-033). Those blocks are not news: a new one goes in time order among them, right
   * after the session's own transcript (rows `h-`/`r-`), never below what was said or arrived since
   * (one found later by "load older", or in an older day of the alert log).
   */
  fun placeArrivals(messages: List<ChatMessage>, blocks: List<ThreadBlock>, history: List<ThreadBlock> = emptyList()): List<ChatMessage> {
    val at = history.associate { "x-${it.key}#" to it.atEpochSec }
    fun historyOf(m: ChatMessage): Double? = if (m.key.startsWith("x-")) at[m.key.substringBeforeLast('#') + "#"] else null
    val placed = history.sortedBy { it.atEpochSec }.fold(messages) { out, b ->
      val prefix = "x-${b.key}#"
      val here = out.indexOfFirst { it.key.startsWith(prefix) }
      if (here >= 0) return@fold out.take(here) + arrivalRows(b) + out.drop(here).filterNot { it.key.startsWith(prefix) }
      val newer = out.indexOfFirst { m -> historyOf(m)?.let { it > b.atEpochSec } == true }
      val index = if (newer >= 0) newer else out.indexOfLast { m -> m.key.startsWith("h-") || m.key.startsWith("r-") || historyOf(m) != null } + 1
      out.take(index) + arrivalRows(b) + out.drop(index)
    }
    return placeNew(placed, blocks)
  }

  private fun placeNew(messages: List<ChatMessage>, blocks: List<ThreadBlock>): List<ChatMessage> =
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
  /** What came before opening but after the continued session's last activity, oldest first: shown after its transcript (D-033). */
  val afterLive: List<ThreadBlock> = emptyList(),
  val hasOlder: Boolean = false,
  val loadingOlder: Boolean = false,
  val error: String? = null,
)

/**
 * The older part of one bot's conversation on one server: its stored sessions, newest first in
 * pages of [PAGE], turned into [ThreadBlock]s and merged with that bot's host alerts from that
 * server: the server's alert log ([alertLogDir], read for the days the timeline covers) and the
 * alerts this phone recorded (D-029). The session being continued is left out; its live
 * [ChatViewModel] shows it below. Which one that is: [BotThread.target].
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
  /** The server's alert log folder (Settings, D-015), e.g. /opt/alerts; null = only the alerts this phone recorded. */
  private val alertLogDir: String? = null,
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
  /** The alert log's files read so far → this bot's alerts in them. */
  private val logFiles = mutableMapOf<String, List<BotThread.LoggedAlert>>()
  /** The newest log file when the log was last read: it (and any newer) may have grown since. */
  private var logNewest: String? = null
  private var logReadAtMs = 0L
  /** Keys host alerts were shown under in the live chat: an alert keeps its key there whichever copy (log, phone) comes later. */
  private val liveAlertKeys = mutableSetOf<String>()
  /** The same for host alerts shown after the continued session's transcript (D-033). */
  private val lateAlertKeys = mutableSetOf<String>()
  /** The last activity of the conversation the live chat continues (null = a new one): later blocks go below it (D-033). */
  private var liveSinceSec: Double? = null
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

  private fun onlineApi() = connection.api?.takeIf { (connection.state.value as? LinkState.Online)?.server?.id == serverId }

  private suspend fun firstPage() {
    // A tapped notification may arrive while the app is still signing in (or switching to this
    // bot's server): wait for that link, so the run it announced is continued, not a new chat.
    withTimeoutOrNull(linkWaitMs) { connection.state.first { it is LinkState.Online && it.server.id == serverId } }
    val api = onlineApi()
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
    // The main conversation may be days older than a page of cron runs: asked for apart when not on it.
    val main = if (fresh) null else BotThread.main(page.items) ?: runCatching {
      withContext(Dispatchers.IO) { api.sessions(profile, MAIN_LOOKUP, source = BotThread.MAIN_SOURCES.first()) }.items
    }.getOrNull()?.let(BotThread::main)
    page.items.forEach { seen[it.id] = BotThread.mark(it) }
    total = page.total
    loaded += read(page.items.filterNot { it.id == main?.id })
    offset += page.items.size
    complete = !(total?.let { offset < it } ?: (page.items.size >= PAGE))
    readLog(refresh = true)
    // Whether the message box sits right under a cron report: decided on the timeline as shown.
    val shown = BotThread.merge(loaded, hostAlerts().map { it.block() }, complete)
    val target = if (fresh) null else BotThread.target(main, page.items, shown, now())
    if (target != null && target.id != main?.id) {
      // A cron run is continued: it leaves the history, and the main conversation joins it there.
      loaded.removeAll { it.key == "s-" + target.key }
      main?.takeIf { m -> page.items.any { it.id == m.id } }?.let { loaded += read(listOf(it)) }
    }
    target?.let { live += it.id }
    liveSinceSec = target?.lastActiveEpochSec
    _state.update { it.copy(resolved = true, targetId = target?.id, targetIsCron = target?.source == "cron", hasOlder = !complete) }
    remerge()
  }

  /** [sessions] as timeline blocks (a session that cannot be read, or shows nothing, is left out). */
  private suspend fun read(sessions: List<SessionSummary>): List<ThreadBlock> {
    val api = connection.api ?: return emptyList()
    return withContext(Dispatchers.IO) {
      sessions.map { s ->
        async { runCatching { BotThread.block(s, api.sessionMessages(s.id, s.profile ?: profile)) }.getOrNull() }
      }.awaitAll().filterNotNull()
    }
  }

  /**
   * Reads the server's alert log for the days the timeline covers (all of it, up to [MAX_LOG_FILES]
   * days, once every session is loaded). A file is read once, except the newest, which grows: read
   * again when [refresh]. A server that does not let the log be read (403, no such folder) leaves
   * the phone's alerts alone in the timeline.
   */
  private suspend fun readLog(refresh: Boolean) {
    val dir = alertLogDir?.trim()?.trimEnd('/')?.ifEmpty { null } ?: return
    val api = onlineApi() ?: return
    val floor = if (complete) null else loaded.minOfOrNull { it.atEpochSec }
    val have = logFiles.keys.toSet()
    val newest = logNewest
    val got = try {
      withContext(Dispatchers.IO) {
        val names = api.listFiles(dir).filter(AlertLog::isLogFile).sorted()
        // A day of slack: the host names its files by its own clock.
        val from = floor?.let { AlertLog.fileName(it - 86_400) }
        val wanted = names.filter { from == null || it >= from }.takeLast(MAX_LOG_FILES).ifEmpty { names.takeLast(1) }
        val stale = wanted.filter { it !in have || (refresh && newest != null && it >= newest) || (refresh && newest == null) }
        names.lastOrNull() to stale.associateWith { n -> BotThread.logged(n, AlertLog.parse(api.readText("$dir/$n").orEmpty())).filter { it.profile == profile } }
      }
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (e: Exception) {
      android.util.Log.w(TAG, "alert log unreadable: ${e.javaClass.simpleName} ${e.message}")
      return
    }
    logFiles += got.second
    got.first?.let { logNewest = it }
    if (refresh) logReadAtMs = (now() * 1000).toLong()
  }

  private fun hostAlerts() = BotThread.hostAlerts(logFiles.values.flatten(), BotThread.alertsOf(alerts.value, serverId, profile))

  private suspend fun watchForArrivals() {
    var failures = 0
    while (true) {
      // A server that keeps failing is asked less often; an alert (the nudge) still looks at once.
      val nudged = withTimeoutOrNull(BotThread.pollDelay(pollMs, failures)) { nudge.receive() } != null
      foreground.first { it }
      failures = try { checkArrivals(nudged); 0 } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failures + 1 }
    }
  }

  private suspend fun checkArrivals(nudged: Boolean) {
    val api = onlineApi() ?: return
    // The log's newest file is read again when the phone heard of an alert, else once a minute.
    val nowMs = (now() * 1000).toLong()
    if (nudged || nowMs - logReadAtMs >= LOG_REFRESH_MS) readLog(refresh = true)
    val page = withContext(Dispatchers.IO) { api.sessions(profile, PAGE) }
    val found = BotThread.arrivals(page.items, seen, arrived.keys, live)
    if (found.isNotEmpty()) {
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
          loaded += read(page.items.filterNot { it.id == _state.value.targetId || it.id in arrived || it.id in live })
          offset += page.items.size
          complete = !(total?.let { offset < it } ?: (page.items.size >= PAGE))
          // The days the newly loaded sessions cover.
          readLog(refresh = false)
          _state.update { it.copy(hasOlder = !complete, loadingOlder = false) }
          remerge()
        }
        .onFailure { e -> _state.update { it.copy(loadingOlder = false, error = e.message) } }
    }
  }

  private fun remerge() {
    val before = mutableListOf<ThreadBlock>()
    val later = mutableListOf<Pair<Long, ThreadBlock>>()
    val lateAlerts = mutableListOf<ThreadBlock>()
    val since = liveSinceSec
    hostAlerts().forEach { h ->
      val shownLive = h.keys.firstOrNull { it in liveAlertKeys }
      val shownLate = h.keys.firstOrNull { it in lateAlertKeys }
      when {
        shownLive != null || (shownLate == null && h.atEpochSec * 1000 >= openedAtMs) -> {
          val key = shownLive ?: h.keys.first().also { liveAlertKeys += it }
          later += (h.atEpochSec * 1000).toLong() to h.block(key)
        }
        // Newer than the continued conversation: after its messages (D-033), keeping its key there like an arrival.
        shownLate != null || BotThread.afterLive(h.atEpochSec, since) -> lateAlerts += h.block(shownLate ?: h.keys.first().also { lateAlertKeys += it })
        else -> before += h.block()
      }
    }
    // Every loaded session still bounds where unloaded ones may fall (the alert floor), so the split comes after the merge.
    val (history, lateSessions) = BotThread.aroundLive(BotThread.merge(loaded.distinctBy { b -> b.key }, before, complete), since)
    val sessions = arrived.values.mapNotNull { (at, b) -> b?.let { at to it } }
    val arrivals = (sessions + later).sortedBy { it.first }.map { it.second }
    _state.update { it.copy(blocks = history, arrivals = arrivals, afterLive = (lateSessions + lateAlerts).sortedBy { b -> b.atEpochSec }) }
  }

  private companion object {
    const val TAG = "ThreadViewModel"
    const val PAGE = 8
    /** How many of the bot's own conversations are asked for when none is on the first page. */
    const val MAIN_LOOKUP = 5
    /** How many days of the alert log the timeline reads at most. */
    const val MAX_LOG_FILES = 31
    const val LOG_REFRESH_MS = 60_000L
  }
}
