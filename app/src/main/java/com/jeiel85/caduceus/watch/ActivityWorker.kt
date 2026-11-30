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

/** Every 15 minutes on any network (Android may stretch it in Doze): notifies finished cron runs. */
class ActivityWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    if (!WatchPrefs.cronAlerts(applicationContext)) return Result.success()
    val c = applicationContext.container
    ActivityCheck(
      c.http, c.store, c.connection, WatchPrefs.baselines(applicationContext),
      notify = { server, job, runSessionId, result ->
        // Already pushed through ntfy (D-013): the baseline still moves on, but no second alert.
        if (c.recentAlerts.claim(job.id)) c.activityNotifier.cronFinished(server, job, runSessionId, result)
      },
      alertDir = WatchPrefs.alertLogDir(applicationContext),
      alert = { server, entry ->
        // The same alert may have come through ntfy first (D-015).
        if (c.recentAlerts.claim(com.jeiel85.caduceus.push.RecentAlerts.alertKey(entry.text))) {
          c.activityNotifier.botAlert(server.id, server.name, entry.profile ?: "default", entry.text)
        }
      },
      names = c.botNames::put,
      ntfy = { server, api, jobs -> c.ntfySync.syncServer(server, api, jobs) },
    ).run { isStopped }
    return Result.success()
  }
}

/** Settings > Notifications > "Cron job results" (on by default). */
object WatchPrefs {
  private const val KEY_CRON = "watch_cron"
  private const val KEY_ALERT_DIR = "watch_alert_dir"

  fun cronAlerts(context: Context) = context.container.settings.getBoolean(KEY_CRON, true)

  fun setCronAlerts(context: Context, on: Boolean) {
    context.container.settings.edit().putBoolean(KEY_CRON, on).apply()
    // Turned back on later: start from what is there now instead of reporting every run in between.
    if (!on) baselines(context).edit().clear().apply()
    ActivityScheduler.sync(context)
  }

  /**
   * Settings > Notifications > "Server alert log": a folder on the Hermes host holding the
   * `alerts-YYYY-MM-DD.log` files of alerts sent around Hermes (D-015). Null = not watched.
   */
  fun alertLogDir(context: Context): String? = context.container.settings.getString(KEY_ALERT_DIR, null)?.trim()?.ifEmpty { null }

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
    if (!WatchPrefs.cronAlerts(context)) {
      wm.cancelUniqueWork(WORK_NAME)
      return
    }
    val request = PeriodicWorkRequestBuilder<ActivityWorker>(15, TimeUnit.MINUTES)
      .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
      .build()
    wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
  }
}
