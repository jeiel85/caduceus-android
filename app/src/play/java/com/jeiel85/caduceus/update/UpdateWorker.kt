package com.jeiel85.caduceus.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.R
import java.util.concurrent.TimeUnit

/**
 * Play build: twice a day, ask Google Play whether a newer version is out, and say so once per
 * version, so a tester who turned Play's auto-update off still hears about it. Same class name as the
 * GitHub build's worker (tools/check_r8_keep.py checks both).
 */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    try {
      runCheck(applicationContext)
    } catch (e: Exception) {
      if (e is kotlinx.coroutines.CancellationException) throw e
      Log.w("UpdateWorker", "background store update check failed", e) // the next period tries again
    }
    return Result.success()
  }

  companion object {
    /** The setting is read again after the check: turned off meanwhile, the notice must not come back. */
    suspend fun runCheck(context: Context) {
      val prefs = StoreUpdatePrefs(context)
      if (!prefs.notify) return
      val result = StoreUpdates.check(context)
      if (!prefs.notify) return
      when (result) {
        is StoreResult.Available ->
          if (StoreUpdatePolicy.shouldNotify(result.versionCode, prefs.notifiedVersionCode) && UpdateNotifier.show(context)) {
            prefs.notifiedVersionCode = result.versionCode
          }
        StoreResult.UpToDate -> UpdateNotifier.cancel(context)
        StoreResult.NotFromPlay, StoreResult.Failed -> Unit
      }
    }
  }
}

/** Keeps [UpdateWorker] scheduled to match Settings > "Tell me when a new version is out". */
object UpdateScheduler {
  private const val WORK_NAME = "play_update"

  /** Idempotent: KEEP leaves an existing schedule alone, so opening the app often does not postpone it. */
  fun sync(context: Context) {
    val wm = WorkManager.getInstance(context)
    if (!StoreUpdatePrefs(context).notify) {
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

/** What the Play build's update notice remembers. */
class StoreUpdatePrefs(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("store_update", Context.MODE_PRIVATE)

  /** Background check and notification; on by default. The in-app banner shows either way. */
  var notify: Boolean
    get() = prefs.getBoolean("notify", true)
    set(v) = prefs.edit().putBoolean("notify", v).apply()

  var notifiedVersionCode: Int
    get() = prefs.getInt("notified", 0)
    set(v) = prefs.edit().putInt("notified", v).apply()

  /** The version whose banner the user closed; a newer one shows again. */
  var dismissedVersionCode: Int
    get() = prefs.getInt("dismissed", 0)
    set(v) = prefs.edit().putInt("dismissed", v).apply()
}

/** "A new version is on Google Play". Quiet: it is information, not something to act on now. Tap → Play listing. */
object UpdateNotifier {
  private const val CHANNEL_ID = "app_update"
  private const val NOTIFICATION_ID = 1003

  fun canShow(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    val nm = context.getSystemService(NotificationManager::class.java)
    if (nm.getNotificationChannel(CHANNEL_ID) == null) {
      nm.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, AppLocale.wrap(context).getString(R.string.upd_channel), NotificationManager.IMPORTANCE_LOW)
          .apply { description = AppLocale.wrap(context).getString(R.string.upd_channel_desc) },
      )
    }
    return nm.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
  }

  /** False when Android would not show it (permission or channel off); the caller then does not count it as notified. */
  fun show(context: Context): Boolean {
    if (!canShow(context)) return false
    val open = PendingIntent.getActivity(
      context, NOTIFICATION_ID, StoreUpdates.storeIntent(context),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val n = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_launcher_mono)
      .setContentTitle(AppLocale.wrap(context).getString(R.string.upd_notif_available))
      .setContentText(AppLocale.wrap(context).getString(R.string.upd_notif_available_text))
      .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setOnlyAlertOnce(true)
      .setContentIntent(open)
      .setAutoCancel(true)
      .build()
    return try {
      NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n)
      true
    } catch (_: SecurityException) {
      false // permission revoked between canShow() and notify()
    }
  }

  fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
}
