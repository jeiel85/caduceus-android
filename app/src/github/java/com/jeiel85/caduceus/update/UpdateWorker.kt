package com.jeiel85.caduceus.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jeiel85.caduceus.MainActivity
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.R
import java.util.concurrent.TimeUnit

/** Twice a day on any network: check the latest release, then install it silently or notify once. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    if (!UpdatePrefs(applicationContext).backgroundCheck) return Result.success()
    try {
      GithubUpdates.backgroundCheck(applicationContext) { isStopped }
    } catch (e: Exception) {
      if (e is kotlinx.coroutines.CancellationException) throw e
      // Nothing to tell the user about a failed background check; the next period tries again.
      Log.w("UpdateWorker", "background update check failed", e)
    }
    return Result.success()
  }
}

/** Keeps [UpdateWorker] scheduled to match Settings > "Check in the background". */
object UpdateScheduler {
  private const val WORK_NAME = "github_update"

  /** Idempotent: KEEP leaves an existing schedule alone, so opening the app often does not postpone it. */
  fun sync(context: Context) {
    val wm = WorkManager.getInstance(context)
    if (!UpdatePrefs(context).backgroundCheck) {
      wm.cancelUniqueWork(WORK_NAME)
      UpdateNotifier.cancel(context)
      return
    }
    val request = PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS, 1, TimeUnit.HOURS)
      .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
      .setInitialDelay(1, TimeUnit.HOURS)
      .build()
    wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
  }
}

/** "New version available" and, after an install, "Updated". One id, so the second replaces the first. */
object UpdateNotifier {
  private const val CHANNEL_ID = "app_update"
  private const val NOTIFICATION_ID = 1003

  /** Only when the user will actually see it (permission, app and channel notifications on). */
  fun canShow(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    val nm = context.getSystemService(NotificationManager::class.java)
    if (nm.getNotificationChannel(CHANNEL_ID) == null) {
      nm.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, AppLocale.wrap(context).getString(R.string.upd_channel), NotificationManager.IMPORTANCE_DEFAULT)
          .apply { description = AppLocale.wrap(context).getString(R.string.upd_channel_desc) },
      )
    }
    // Android drops posts to a channel the user turned off without an error; those do not count as shown.
    return nm.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
  }

  fun showAvailable(context: Context, versionName: String): Boolean =
    post(context, AppLocale.wrap(context).getString(R.string.upd_notif_available, versionName), AppLocale.wrap(context).getString(R.string.upd_notif_available_text), silent = false)

  fun showUpdated(context: Context, versionName: String): Boolean =
    post(context, AppLocale.wrap(context).getString(R.string.upd_notif_updated, versionName), AppLocale.wrap(context).getString(R.string.upd_notif_updated_text), silent = true)

  fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

  private fun post(context: Context, title: String, text: String, silent: Boolean): Boolean {
    if (!canShow(context)) return false
    val open = PendingIntent.getActivity(
      context, NOTIFICATION_ID,
      Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val n = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_launcher_mono)
      .setContentTitle(title)
      .setContentText(text)
      .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_DEFAULT)
      .setSilent(silent)
      .setOnlyAlertOnce(true)
      .setContentIntent(open)
      .setAutoCancel(true)
      .build()
    return try {
      NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
      true
    } catch (e: SecurityException) {
      false // permission revoked between canShow() and notify()
    }
  }
}

/**
 * Install-session results from [GithubUpdates], and "this app was just replaced"
 * (`MY_PACKAGE_REPLACED`, delivered to the new version's process). Not exported.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    when (intent.action) {
      Intent.ACTION_MY_PACKAGE_REPLACED -> GithubUpdates.onReplaced(context)
      GithubUpdates.ACTION_INSTALL_STATUS -> {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        GithubUpdates.onInstallStatus(
          context,
          versionCode = intent.getIntExtra(GithubUpdates.EXTRA_VERSION_CODE, 0),
          silent = intent.getBooleanExtra(GithubUpdates.EXTRA_SILENT, false),
          status = status,
          sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
          confirm = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) else null,
          message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
        )
      }
    }
  }
}

/** `PackageInstaller.STATUS_*` failures as a string resource. */
internal fun installStatusText(status: Int): Int = when (status) {
  PackageInstaller.STATUS_FAILURE_BLOCKED -> R.string.upd_fail_blocked
  PackageInstaller.STATUS_FAILURE_INVALID -> R.string.upd_not_apk
  PackageInstaller.STATUS_FAILURE_CONFLICT -> R.string.upd_signer_mismatch
  PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.upd_fail_storage
  PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.upd_fail_incompatible
  else -> R.string.upd_install_failed
}
