package com.jeiel85.caduceus.watch

import android.content.SharedPreferences
import android.util.Log
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.store.ServerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * One background pass over the saved servers: reads each one's cron jobs and reports the runs that
 * finished since the previous pass. Servers reached through an SSH tunnel are skipped (opening a
 * tunnel every 15 minutes is too heavy), as are servers whose saved sign-in no longer works.
 */
class ActivityCheck(
  private val http: OkHttpClient,
  private val store: ServerStore,
  /** The app's own link; reused when it is online to the server being checked (no second sign-in). */
  private val live: Connection?,
  private val prefs: SharedPreferences,
  /** [result] is the run's final answer when it could be read, else null (the alert still goes out). */
  private val notify: (server: ServerConfig, job: CronJob, runSessionId: String?, result: String?) -> Unit,
  /** The host's alert log folder ([AlertLog]); null = not watched. */
  private val alertDir: String? = null,
  /** A new alert from the log. */
  private val alert: (server: ServerConfig, entry: AlertLog.Entry) -> Unit = { _, _ -> },
  /** The server's profiles as just read, for the bot names alerts are shown under. */
  private val names: (serverId: String, profiles: List<com.jeiel85.caduceus.data.model.Profile>) -> Unit = { _, _ -> },
  /** Keeps ntfy delivery in step with the jobs just read (new jobs get the phone's topic, D-017). */
  private val ntfy: (suspend (server: ServerConfig, api: HermesApi, jobs: List<CronJob>) -> Unit)? = null,
  /** Cron-result alerts are on; off, the jobs are still read for [ntfy] but not compared. */
  private val cron: Boolean = true,
  /** Kanban cards that a bot finished, asked about or stopped since the last pass ([KanbanWatch], D-022); null = not watched. */
  private val kanban: ((server: ServerConfig, alerts: List<KanbanWatch.Alert>) -> Unit)? = null,
) {
  suspend fun run(stopped: () -> Boolean = { false }) {
    val servers = store.servers.value
    // Baselines of servers deleted since: a server added again later starts fresh.
    val kept = servers.flatMap { listOf(KEY_PREFIX + it.id, ALERT_PREFIX + it.id, KANBAN_PREFIX + it.id) }.toSet()
    prefs.all.keys.filter { (it.startsWith(KEY_PREFIX) || it.startsWith(ALERT_PREFIX) || it.startsWith(KANBAN_PREFIX)) && it !in kept }.takeIf { it.isNotEmpty() }?.let { stale ->
      prefs.edit().apply { stale.forEach(::remove) }.apply()
    }
    for (server in servers) {
      if (stopped()) return
      if (server.ssh != null) continue
      try {
        check(server)
      } catch (e: Exception) {
        if (e is CancellationException) throw e
        // Unreachable, signed out, or an older dashboard: nothing to tell; the next pass tries again.
        Log.w(TAG, "cron check failed for a saved server: ${e.javaClass.simpleName}")
      }
    }
  }

  internal suspend fun check(server: ServerConfig) {
    val shared = (live?.state?.value as? LinkState.Online)?.takeIf { it.server.id == server.id }?.let { live.api }
    val own = if (shared == null) Connection(http, store) else null
    try {
      val api: HermesApi = if (shared != null) shared else {
        own!!.connect(server).getOrThrow()
        own.api ?: return
      }
      // The cron list failing (one bad answer) must not hold back the alert log and the board: they are read anyway,
      // and the failure is reported after them.
      val jobs = runCatching { withContext(Dispatchers.IO) { api.cronJobs() } }
      jobs.onSuccess { if (cron) checkCron(api, server, it) }
      alertDir?.let { dir -> optional("alert log") { checkAlertLog(api, server, dir) } }
      kanban?.let { tell -> optional("kanban") { checkKanban(api, server, tell) } }
      val list = jobs.getOrThrow()
      ntfy?.invoke(server, api, list)
    } finally {
      own?.disconnect()
    }
  }

  private suspend fun checkCron(api: HermesApi, server: ServerConfig, jobs: List<CronJob>) {
    val key = KEY_PREFIX + server.id
    val outcome = CronWatch.diff(CronWatch.decode(prefs.getString(key, null)), jobs)
    // Several runs at once (the phone was offline for hours): a handful is enough to notice.
    outcome.finished.take(MAX_PER_PASS).forEach { job ->
      // The newest row is this run: its session (agent runs), else the output doc it wrote.
      val run = optional("runs") { api.cronRuns(job.id, 1, job.profile).firstOrNull() }
      val sessionId = run?.takeIf { it.isSession }?.sessionId
      val result = when {
        run == null -> null
        sessionId != null -> optional("result") { api.lastReply(sessionId, job.profile) }
        // A failed script's doc repeats the error the status line already carries.
        job.lastStatus == "error" -> null
        else -> CronWatch.docText(run.preview)
      }
      // Nothing was delivered for it (an unchanged monitor tick, a [SILENT] answer): no alert either,
      // or a watch job every 2 h alerts "finished" with nothing to read.
      val silent = run != null && job.lastStatus == "ok" && (run.suppressed ||
        (if (sessionId != null) result?.let(CronWatch::isSilence) == true else CronWatch.isSilentDoc(run.preview)))
      if (!silent) notify(server, job, sessionId, result)
    }
    prefs.edit().putString(key, CronWatch.encode(outcome.baseline)).apply()
  }

  /**
   * The kanban board against the one seen last pass. A server without the kanban plugin (404) is
   * skipped quietly; its baseline is not touched.
   */
  private fun checkKanban(api: HermesApi, server: ServerConfig, tell: (ServerConfig, List<KanbanWatch.Alert>) -> Unit) {
    val board = try {
      com.jeiel85.caduceus.data.net.KanbanApi(api).board()
    } catch (e: com.jeiel85.caduceus.data.net.ApiException) {
      if (e.code == 404) return else throw e
    }
    val key = KANBAN_PREFIX + server.id
    val (next, alerts) = KanbanWatch.diff(KanbanWatch.decode(prefs.getString(key, null)), board.tasks)
    if (alerts.isNotEmpty()) tell(server, alerts.take(MAX_PER_PASS))
    prefs.edit().putString(key, KanbanWatch.encode(next)).apply()
  }

  /** The host's alert log ([AlertLog]): alerts written since the last pass, under the bot that sent them. */
  private fun checkAlertLog(api: HermesApi, server: ServerConfig, dir: String) {
    val folder = dir.trimEnd('/')
    val names = api.listFiles(folder).filter(AlertLog::isLogFile).sorted().takeLast(2)
    if (names.isEmpty()) return
    val key = ALERT_PREFIX + server.id
    val mark = AlertLog.Mark.decode(prefs.getString(key, null))
    // Files older than the mark are not read again.
    val files = names.filter { if (mark == null) it == names.last() else it >= mark.name }
      .map { it to AlertLog.parse(api.readText("$folder/$it").orEmpty()) }
    val (next, fresh) = AlertLog.diff(mark, files)
    if (fresh.isNotEmpty()) {
      // Names as the server has them now (a renamed bot); kept for later passes and the app.
      runCatching { names(server.id, api.profiles()) }
      fresh.takeLast(MAX_PER_PASS).forEach { alert(server, it) }
    }
    next?.let { prefs.edit().putString(key, it.encode()).apply() }
  }

  /** Extra detail for an alert: on failure the alert goes out without it, so it is logged, not thrown. */
  private suspend fun <T> optional(what: String, read: () -> T): T? = try {
    withContext(Dispatchers.IO) { read() }
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    Log.w(TAG, "cron $what unavailable: ${e.javaClass.simpleName}")
    null
  }

  companion object {
    private const val TAG = "ActivityCheck"
    const val KEY_PREFIX = "cron."
    const val ALERT_PREFIX = "alerts."
    const val KANBAN_PREFIX = "kanban."
    const val MAX_PER_PASS = 5
  }
}
