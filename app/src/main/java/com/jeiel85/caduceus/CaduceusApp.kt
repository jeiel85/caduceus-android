package com.jeiel85.caduceus

import android.app.Application
import android.content.Context
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.store.KeystoreSecretBox
import com.jeiel85.caduceus.data.store.ServerStore
import okhttp3.OkHttpClient
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security
import java.util.concurrent.TimeUnit

/** Hand-wired dependencies; small enough that a DI framework would only add weight (docs/DECISIONS.md D-002). */
class AppContainer(context: Context) {
  val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()
  val store = ServerStore(context.getSharedPreferences("caduceus", Context.MODE_PRIVATE), KeystoreSecretBox())
  val connection = Connection(http, store)
  val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
  /** The app lock (docs/DECISIONS.md D-026). */
  val appLock = com.jeiel85.caduceus.ui.lock.AppLock(settings)
  /** Text, photos or files another app shared to this one; consumed by AppRoot, which asks for the bot. */
  val incomingShare = kotlinx.coroutines.flow.MutableStateFlow<com.jeiel85.caduceus.ui.chat.SharedContent?>(null)
  /** A connect link opened from outside (QR via the camera app, a tapped link); consumed by AppRoot. */
  val incomingLink = kotlinx.coroutines.flow.MutableStateFlow<com.jeiel85.caduceus.data.ConnectLink?>(null)
  /** True while an activity is started; chats post notifications only when it is false. */
  val foreground = kotlinx.coroutines.flow.MutableStateFlow(false)
  /** Approval answers picked from a notification action, consumed by the open chat. */
  val inputActions = kotlinx.coroutines.flow.MutableSharedFlow<com.jeiel85.caduceus.ui.chat.InputAction>(extraBufferCapacity = 8)
  val notifier by lazy { com.jeiel85.caduceus.ui.notify.InputNotifier(context.applicationContext) }
  /** Finished replies and cron runs (docs/DECISIONS.md D-013). */
  val activityNotifier by lazy { com.jeiel85.caduceus.ui.notify.ActivityNotifier(context.applicationContext, alertHistory, botNames, botAvatars) }
  /** The notification center's list, kept only on this phone. */
  val alertHistory by lazy { com.jeiel85.caduceus.ui.notify.AlertHistory(context.getSharedPreferences("alert_history", Context.MODE_PRIVATE)) }
  /** Set by a tapped alert that has no conversation to open; consumed by AppRoot. */
  val openCenter = kotlinx.coroutines.flow.MutableStateFlow(false)
  /** One alert per cron run when both the ntfy push and the 15-minute check see it. */
  val recentAlerts = com.jeiel85.caduceus.push.RecentAlerts(context.getSharedPreferences("recent_alerts", Context.MODE_PRIVATE))
  /** Bot names per server for notifications raised in the background. */
  val botNames = com.jeiel85.caduceus.data.store.BotNames(context.getSharedPreferences("bot_names", Context.MODE_PRIVATE))
  /** Bot pictures per server for notifications raised in the background (the bot's face, as Telegram shows it). */
  val botAvatars = com.jeiel85.caduceus.data.store.BotAvatars(java.io.File(context.filesDir, "bot_avatars"))
  /** "Every alert through ntfy": Hermes' ntfy settings and cron targets kept in step (docs/DECISIONS.md D-017). */
  val ntfySync by lazy {
    val app = context.applicationContext
    com.jeiel85.caduceus.push.NtfySync(app.getSharedPreferences("ntfy_sync", Context.MODE_PRIVATE), store, http, connection) {
      com.jeiel85.caduceus.push.PushState(app).endpoint?.let(com.jeiel85.caduceus.push.NtfyTarget::from)
    }
  }
  /** Hermes lifecycle events that came through ntfy: a finished answer, an approval or a question waiting (D-018). */
  val hookAlerts by lazy {
    val app = context.applicationContext
    com.jeiel85.caduceus.push.HookAlerts(
      wanted = { ntfySync.enabled == true },
      foreground = foreground,
      server = { store.activeServerId?.let(store::get) },
      names = botNames,
      notifier = activityNotifier,
      fillReply = { server, e, bot ->
        com.jeiel85.caduceus.push.PushDetailWorker.fillReply(app, server.id, e.sessionId, e.profile, bot, e.failed)
      },
      wantsTasks = { com.jeiel85.caduceus.watch.WatchPrefs.kanbanAlerts(app) },
      fillTask = { server, e -> com.jeiel85.caduceus.push.PushDetailWorker.fillTask(app, server.id, e.taskId) },
    )
  }
  /** A chat to open from a tapped notification; consumed by AppRoot. */
  val openChat = kotlinx.coroutines.flow.MutableStateFlow<com.jeiel85.caduceus.ui.notify.OpenChat?>(null)
}

class CaduceusApp : Application() {
  lateinit var container: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    // Android ships a trimmed "BC" provider without Ed25519/X25519; JSch needs the full one.
    Security.removeProvider("BC")
    Security.insertProviderAt(BouncyCastleProvider(), 1)
    container = AppContainer(this)
    // A new process holds no gateway socket, so approval/question alerts left from the last one can
    // no longer be answered. Other notifications (app updates) stay.
    val nm = getSystemService(android.app.NotificationManager::class.java)
    nm.activeNotifications.filter { it.tag == com.jeiel85.caduceus.ui.notify.InputNotifier.TAG }.forEach { nm.cancel(it.tag, it.id) }
  }
}

val Context.container: AppContainer get() = (applicationContext as CaduceusApp).container
