package com.jeiel85.caduceus.watch

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jeiel85.caduceus.container
import java.util.concurrent.TimeUnit

/**
 * Every 15 minutes on any network (Android may stretch it in Doze): notifies finished cron runs, and
 * keeps ntfy delivery in step (D-017) — the latter also when cron-result alerts are switched off.
 */
class ActivityWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    val c = applicationContext.container
    val cron = WatchPrefs.cronAlerts(applicationContext)
    val tasks = WatchPrefs.kanbanAlerts(applicationContext)
    if (!cron && !tasks) {
      if (c.ntfySync.needsUpkeep()) c.ntfySync.syncAll(upkeep = true) { isStopped }
      ntfyCleanup()
      com.jeiel85.caduceus.push.PushBattery.remindIfDue(applicationContext)
      return Result.success()
    }
    ActivityCheck(
      c.http, c.store, c.connection, WatchPrefs.baselines(applicationContext),
      notify = { server, job, runSessionId, result ->
        // Already pushed through ntfy (D-013): the baseline still moves on, but no second alert.
        if (c.recentAlerts.claim(job.id)) c.activityNotifier.cronFinished(server, job, runSessionId, result)
      },
      alertDir = if (cron) WatchPrefs.alertLogDir(applicationContext) else null,
      alert = { server, entry ->
        // The same alert may have come through ntfy first (D-015).
        if (c.recentAlerts.claim(com.jeiel85.caduceus.push.RecentAlerts.alertKey(entry.text))) {
          c.activityNotifier.botAlert(server.id, server.name, entry.profile ?: "default", entry.text)
        }
      },
      names = c.botNames::put,
      ntfy = { server, api, jobs -> c.ntfySync.syncServer(server, api, jobs) },
      cron = cron,
      kanban = if (!tasks) null else { server, alerts ->
        // Already told through ntfy (D-022), or the user finished it in the app: no second alert.
        alerts.filter { c.recentAlerts.claim(KanbanWatch.alertKey(server.id, it)) }
          .forEach { c.activityNotifier.task(server.id, server.name, it) }
      },
    ).run { isStopped }
    WatchPrefs.checkedNow(applicationContext)
    ntfyCleanup()
    // Pushes held back by battery optimization reach the phone only when the app is opened (D-032).
    com.jeiel85.caduceus.push.PushBattery.remindIfDue(applicationContext)
    return Result.success()
  }

  /** ntfy switched off and taken back everywhere: let the distributor go and drop the schedule if nothing else needs it. */
  private fun ntfyCleanup() {
    val sync = applicationContext.container.ntfySync
    if (!sync.cleanedUp()) return
    if (com.jeiel85.caduceus.push.PushState(applicationContext).token != null) com.jeiel85.caduceus.push.UnifiedPush.unregister(applicationContext)
    ActivityScheduler.sync(applicationContext)
  }
}

/** Settings > Notifications > "Cron job results" and "Tasks" (both on by default). */
object WatchPrefs {
  private const val KEY_CRON = "watch_cron"
  private const val KEY_KANBAN = "watch_kanban"
  private const val KEY_ALERT_DIR = "watch_alert_dir"

  private const val KEY_CHECKED = "watch_checked_ms"

  /** When the background check last ran to its end (0: never): Android may run it much later than every 15 minutes. */
  fun lastCheckedMs(context: Context) = context.container.settings.getLong(KEY_CHECKED, 0L)
  fun checkedNow(context: Context) = context.container.settings.edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply()

  fun cronAlerts(context: Context) = context.container.settings.getBoolean(KEY_CRON, true)

  /** Kanban cards a bot finished, asked about or stopped (D-022). */
  fun kanbanAlerts(context: Context) = context.container.settings.getBoolean(KEY_KANBAN, true)

  fun setKanbanAlerts(context: Context, on: Boolean) {
    context.container.settings.edit().putBoolean(KEY_KANBAN, on).apply()
    // Turned back on later: what changed in between is not news.
    if (!on) {
      baselines(context).edit().apply {
        baselines(context).all.keys.filter { it.startsWith(ActivityCheck.KANBAN_PREFIX) }.forEach(::remove)
      }.apply()
      // Alerts already up belong to the switch too: turned off means no task alerts on the phone.
      context.container.activityNotifier.clearTasks()
    }
    ActivityScheduler.sync(context)
  }

  fun setCronAlerts(context: Context, on: Boolean) {
    context.container.settings.edit().putBoolean(KEY_CRON, on).apply()
    // Turned back on later: start from what is there now instead of reporting every run in between.
    if (!on) baselines(context).edit().apply {
      baselines(context).all.keys.filterNot { it.startsWith(ActivityCheck.KANBAN_PREFIX) }.forEach(::remove)
    }.apply()
    ActivityScheduler.sync(context)
  }

  /**
   * Settings > Notifications > "Server alert log": a folder on the Hermes host holding the
   * `alerts-YYYY-MM-DD.log` files of alerts sent around Hermes (D-015). Null = not watched.
   * Never set: [DEFAULT_ALERT_DIR] (D-030); a server without it answers 403/404, which the readers
   * already pass over. Saved empty: off.
   */
  fun alertLogDir(context: Context): String? = alertLogDir(context.container.settings)

  fun alertLogDir(prefs: android.content.SharedPreferences): String? =
    (if (prefs.contains(KEY_ALERT_DIR)) prefs.getString(KEY_ALERT_DIR, null) else DEFAULT_ALERT_DIR)?.trim()?.ifEmpty { null }

  /** Where hermes-setting's `notify-telegram.sh` log is mounted in the Hermes container. */
  const val DEFAULT_ALERT_DIR = "/opt/alerts"

  fun setAlertLogDir(context: Context, dir: String) {
    context.container.settings.edit().putString(KEY_ALERT_DIR, dir.trim()).apply()
  }

  fun baselines(context: Context) = context.getSharedPreferences("activity_watch", Context.MODE_PRIVATE)
}

object ActivityScheduler {
  private const val WORK_NAME = "activity_watch"

  /** Idempotent: KEEP leaves an existing schedule alone, so opening the app does not postpone it. */
  fun sync(context: Context) {
    val wm = WorkManager.getInstance(context)
    // ntfy delivery needs the pass too: new jobs get the phone's topic, and turning it off is finished there.
    if (!WatchPrefs.cronAlerts(context) && !WatchPrefs.kanbanAlerts(context) && !context.container.ntfySync.needsUpkeep()) {
      wm.cancelUniqueWork(WORK_NAME)
      return
    }
    val request = PeriodicWorkRequestBuilder<ActivityWorker>(15, TimeUnit.MINUTES)
      .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
      .build()
    wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
  }
}
