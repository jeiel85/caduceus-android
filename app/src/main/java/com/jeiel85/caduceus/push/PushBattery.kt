package com.jeiel85.caduceus.push

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.notificationsAllowed

/**
 * Whether Android's battery management may hold back ntfy pushes (docs/DECISIONS.md D-032). A push
 * travels ntfy.sh → the distributor app → a broadcast to this app; while either app is battery
 * "optimized" (Samsung's default) the phone may deliver it only when the app is next opened.
 * Neither app can change that setting itself without a permission Play restricts, so the app shows
 * it in Settings and reminds the user now and then, and opens the app's system page to change it.
 */
object PushBattery {
  private const val KEY_REMINDED = "push_battery_reminded_ms"
  private const val NOTIFICATION_ID = 0x5ba77e
  private const val TAG = "push_battery"
  const val REMIND_EVERY_MS = 7L * 24 * 60 * 60 * 1000

  /** True when [pkg] runs under battery optimization or background restriction. */
  fun limited(context: Context, pkg: String): Boolean {
    val pm = context.getSystemService(PowerManager::class.java) ?: return false
    if (!pm.isIgnoringBatteryOptimizations(pkg)) return true
    // Samsung's "Restricted" (and Android's background restriction) is only readable for this app.
    if (pkg == context.packageName && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      if (context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true) return true
    }
    return false
  }

  /**
   * The apps a push passes through that are held back, this app first. Empty when ntfy is off or
   * not registered: then nothing comes through ntfy to be late.
   */
  fun limitedApps(context: Context): List<String> {
    if (context.container.ntfySync.enabled != true) return emptyList()
    val state = PushState(context)
    val distributor = state.distributor?.takeIf { state.endpoint != null } ?: return emptyList()
    return listOf(context.packageName, distributor).distinct().filter { limited(context, it) }
  }

  /** The app's own system page, where Samsung and Android 12+ show its battery choice. */
  fun settingsIntent(pkg: String): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

  fun openSettings(context: Context, pkg: String) {
    runCatching { context.startActivity(settingsIntent(pkg)) }
  }

  /** Whether to remind now: something is held back and the last reminder is a week old (or none). */
  fun due(limited: Boolean, lastRemindedMs: Long, nowMs: Long): Boolean =
    limited && (lastRemindedMs <= 0L || nowMs - lastRemindedMs >= REMIND_EVERY_MS || nowMs < lastRemindedMs)

  /**
   * From the background check: posts the reminder when [due]. Once nothing is held back the clock
   * resets, so a setting that later goes back to "optimized" (an update, a phone reset) is told at once.
   */
  fun remindIfDue(context: Context, now: Long = System.currentTimeMillis()) {
    val prefs = context.container.settings
    val apps = limitedApps(context)
    if (apps.isEmpty()) {
      if (prefs.contains(KEY_REMINDED)) prefs.edit().remove(KEY_REMINDED).apply()
      NotificationManagerCompat.from(context).cancel(TAG, NOTIFICATION_ID)
      return
    }
    if (!due(true, prefs.getLong(KEY_REMINDED, 0L), now) || !notificationsAllowed(context)) return
    // The notifier creates the alert channel when first built; on a fresh install this may be the first alert.
    context.container.activityNotifier
    val res = AppLocale.wrap(context)
    val names = apps.joinToString(", ") { UnifiedPush.label(context, it) }
    val tap = PendingIntent.getActivity(
      context, NOTIFICATION_ID, settingsIntent(apps.first()),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val text = res.getString(R.string.push_battery_notif_text, names)
    val n = NotificationCompat.Builder(context, ActivityNotifier.CHANNEL)
      .setSmallIcon(R.drawable.ic_stat_notify)
      .setContentTitle(res.getString(R.string.push_battery_notif_title))
      .setContentText(text)
      .setStyle(NotificationCompat.BigTextStyle().bigText(text))
      .setContentIntent(tap)
      .setAutoCancel(true)
      .setOnlyAlertOnce(true)
      .build()
    try {
      NotificationManagerCompat.from(context).notify(TAG, NOTIFICATION_ID, n)
      prefs.edit().putLong(KEY_REMINDED, now).apply()
    } catch (_: SecurityException) {
      // Notification permission withdrawn between the check and the post: try again next time.
    }
  }
}
