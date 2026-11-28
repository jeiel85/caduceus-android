package com.jeiel85.caduceus.ui.notify

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jeiel85.caduceus.container

/** True when this app's notifications can be shown (permission on Android 13+, and not blocked). */
fun notificationsAllowed(context: Context): Boolean {
  if (Build.VERSION.SDK_INT >= 33 &&
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
  ) return false
  return NotificationManagerCompat.from(context).areNotificationsEnabled()
}

/** The system screen for this app's notifications (where a refused permission can be turned back on). */
fun openNotificationSettings(context: Context) {
  val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
  } else {
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
  }
  context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * Asks for notification permission (Android 13+). By default only once per install, at the first
 * moment it matters (opening the app with cron alerts on, the first sent message); [always] asks
 * again, for a switch the user just turned on.
 */
@Composable
fun rememberNotificationAsk(always: Boolean = false, onResult: (Boolean) -> Unit = {}): () -> Unit {
  if (Build.VERSION.SDK_INT < 33) return {}
  val context = LocalContext.current
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
  return remember(context, always) {
    {
      val settings = context.container.settings
      val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
      if (!granted && (always || !settings.getBoolean("notif_asked", false))) {
        settings.edit().putBoolean("notif_asked", true).apply()
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }
}
