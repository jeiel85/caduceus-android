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
) {
  suspend fun run(stopped: () -> Boolean = { false }) {
    val servers = store.servers.value
    // Baselines of servers deleted since: a server added again later starts fresh.
    val kept = servers.map { KEY_PREFIX + it.id }.toSet()
    prefs.all.keys.filter { it.startsWith(KEY_PREFIX) && it !in kept }.takeIf { it.isNotEmpty() }?.let { stale ->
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
      val jobs = withContext(Dispatchers.IO) { api.cronJobs() }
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
        val silent = run != null && job.lastStatus == "ok" &&
          (if (sessionId != null) result?.let(CronWatch::isSilence) == true else CronWatch.isSilentDoc(run.preview))
        if (!silent) notify(server, job, sessionId, result)
      }
      prefs.edit().putString(key, CronWatch.encode(outcome.baseline)).apply()
    } finally {
      own?.disconnect()
    }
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
    const val MAX_PER_PASS = 5
  }
}
