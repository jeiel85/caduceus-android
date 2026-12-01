package com.jeiel85.caduceus.ui.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jeiel85.caduceus.MainActivity
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ClarifyRequest
import com.jeiel85.caduceus.ui.chat.InputAction
import com.jeiel85.caduceus.ui.chat.InputAlerts

/**
 * Notifications for an agent that is waiting on the user while Caduceus is in the background.
 * They only appear while the app process still holds the gateway socket (no foreground service,
 * docs/DECISIONS.md D-010); "Allow once" / "Deny" answer an approval without opening the app.
 */
class InputNotifier(private val context: Context) : InputAlerts {
  private val nm = NotificationManagerCompat.from(context)

  init {
    createChannel(context)
  }

  override fun approval(req: ApprovalRequest, chatTitle: String) {
    val b = base(req.requestId, AppLocale.wrap(context).getString(R.string.notif_approval_title), req.description.ifEmpty { req.command }, chatTitle)
    if (req.command.isNotEmpty()) b.setStyle(NotificationCompat.BigTextStyle().bigText(listOf(req.description, req.command).filter { it.isNotEmpty() }.joinToString("\n")))
    if ("once" in req.choices) b.addAction(0, AppLocale.wrap(context).getString(R.string.approval_once), action(req.requestId, "once"))
    if ("deny" in req.choices) b.addAction(0, AppLocale.wrap(context).getString(R.string.approval_deny), action(req.requestId, "deny"))
    post(req.requestId, b)
  }

  override fun clarify(req: ClarifyRequest, chatTitle: String) {
    val text = req.questions.joinToString(" · ") { it.question }
    val b = base(req.requestId, AppLocale.wrap(context).getString(R.string.notif_clarify_title), text, chatTitle)
      .setStyle(NotificationCompat.BigTextStyle().bigText(req.questions.joinToString("\n") { it.question }))
    post(req.requestId, b)
  }

  override fun clear(requestId: String) = nm.cancel(TAG, requestId.hashCode())

  /** Chats run on the active server, so that is the one a tapped reply reopens. */
  override fun replied(sessionId: String?, profile: String?, chatTitle: String, text: String, failed: Boolean) {
    val c = context.container
    val open = sessionId?.let { id -> c.store.activeServerId?.let { server -> OpenChat(server, id, profile, chatTitle) } }
    c.activityNotifier.replied(open, chatTitle, text, failed)
  }

  override fun clearReply(sessionId: String) = context.container.activityNotifier.clearReply(sessionId)

  private fun base(requestId: String, title: String, text: String, chatTitle: String): NotificationCompat.Builder {
    val open = PendingIntent.getActivity(
      context, requestId.hashCode(),
      Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return NotificationCompat.Builder(context, CHANNEL)
      .setSmallIcon(R.drawable.ic_stat_notify)
      .setContentTitle(title)
      .setContentText(text)
      .setSubText(chatTitle.ifEmpty { null })
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setContentIntent(open)
      .setAutoCancel(true)
  }

  private fun action(requestId: String, choice: String): PendingIntent = PendingIntent.getBroadcast(
    context, (requestId + choice).hashCode(),
    Intent(context, InputActionReceiver::class.java).putExtra(EXTRA_REQUEST, requestId).putExtra(EXTRA_CHOICE, choice),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
  )

  private fun post(requestId: String, b: NotificationCompat.Builder) {
    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    nm.notify(TAG, requestId.hashCode(), b.build())
  }

  companion object {
    /** Approvals and questions ring as heads-up alerts; [ActivityNotifier] posts the ntfy ones here too. */
    fun createChannel(context: Context) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val ch = NotificationChannel(CHANNEL, AppLocale.wrap(context).getString(R.string.notif_channel), NotificationManager.IMPORTANCE_HIGH)
        ch.description = AppLocale.wrap(context).getString(R.string.notif_channel_desc)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
      }
    }

    const val CHANNEL = "agent_input"
    const val TAG = "input"
    const val EXTRA_REQUEST = "request_id"
    const val EXTRA_CHOICE = "choice"
  }
}

/** Receives a notification action and hands it to the open chat (not exported). */
class InputActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val id = intent.getStringExtra(InputNotifier.EXTRA_REQUEST) ?: return
    val choice = intent.getStringExtra(InputNotifier.EXTRA_CHOICE) ?: return
    NotificationManagerCompat.from(context).cancel(InputNotifier.TAG, id.hashCode())
    val actions = context.container.inputActions
    // No chat is listening (the app was closed since the alert): the answer would go nowhere, so say so.
    if (actions.subscriptionCount.value == 0 || !actions.tryEmit(InputAction(id, choice))) {
      android.widget.Toast.makeText(context, R.string.notif_stale, android.widget.Toast.LENGTH_LONG).show()
    }
  }
}
