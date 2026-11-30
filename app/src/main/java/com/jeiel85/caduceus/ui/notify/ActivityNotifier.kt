package com.jeiel85.caduceus.ui.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.watch.CronWatch

/**
 * What a tapped notification opens: a bot's conversation ([profile], docs/DECISIONS.md D-016), or
 * one stored session when the bot is unknown.
 */
data class OpenChat(val serverId: String, val sessionId: String?, val profile: String?, val title: String) {
  fun into(intent: Intent): Intent = intent
    .putExtra(EXTRA_SERVER, serverId).putExtra(EXTRA_SESSION, sessionId)
    .putExtra(EXTRA_PROFILE, profile).putExtra(EXTRA_TITLE, title)

  companion object {
    private const val EXTRA_SERVER = "open_server"
    private const val EXTRA_SESSION = "open_session"
    private const val EXTRA_PROFILE = "open_profile"
    private const val EXTRA_TITLE = "open_title"

    fun from(intent: Intent?): OpenChat? {
      val server = intent?.getStringExtra(EXTRA_SERVER)?.ifEmpty { null } ?: return null
      val session = intent.getStringExtra(EXTRA_SESSION)?.ifEmpty { null }
      val profile = intent.getStringExtra(EXTRA_PROFILE)?.ifEmpty { null }
      if (session == null && profile == null) return null
      return OpenChat(server, session, profile, intent.getStringExtra(EXTRA_TITLE).orEmpty())
    }

    /** Tapped alerts with no conversation to open (ntfy, a cron run without its session) open the notification center. */
    const val EXTRA_OPEN_CENTER = "open_center"
  }
}

/**
 * "The agent finished": a reply that completed while the app was in the background, and cron runs
 * found by the background check (docs/DECISIONS.md D-013). Unlike approval alerts these stay valid
 * after the process ends, because tapping one only opens the stored conversation. Each one is also
 * kept in the notification center ([AlertHistory]), whether or not Android shows it.
 */
class ActivityNotifier(private val context: Context, private val history: AlertHistory, private val names: com.jeiel85.caduceus.data.store.BotNames) {
  private val nm = NotificationManagerCompat.from(context)

  init {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val ch = NotificationChannel(CHANNEL, AppLocale.wrap(context).getString(R.string.notif_activity_channel), NotificationManager.IMPORTANCE_DEFAULT)
      ch.description = AppLocale.wrap(context).getString(R.string.notif_activity_channel_desc)
      context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }
  }

  /**
   * A finished answer. [show] false keeps it in the notification center only (the user is already in
   * the app); [quiet] posts it over an earlier notification of the same chat without ringing again
   * (the answer filling in "Hermes replied", D-018).
   */
  fun replied(open: OpenChat?, chatTitle: String, text: String, failed: Boolean, show: Boolean = true, quiet: Boolean = false) {
    val title = if (failed) AppLocale.wrap(context).getString(R.string.notif_reply_failed) else AppLocale.wrap(context).getString(R.string.notif_reply_title)
    val body = plainText(text).ifEmpty { return }
    // The same answer can come twice (the live socket and the ntfy event, D-018): listed once, posted over the same notification.
    val now = System.currentTimeMillis()
    val again = open?.sessionId != null && history.entries.value.any {
      it.kind == AlertEntry.KIND_REPLY && it.sessionId == open.sessionId && it.body == body && now - it.atMs < DUPLICATE_MS
    }
    if (!again) {
      history.record(
        AlertEntry(
          newId(), AlertEntry.KIND_REPLY, title, body, chatTitle, now, failed,
          open?.serverId, open?.sessionId, open?.profile, open?.title ?: chatTitle,
        ),
      )
    }
    if (!show) return
    val b = builder(open, replyId(open?.sessionId ?: chatTitle), title, body, quiet = quiet || again)
      .setSubText(chatTitle.ifEmpty { null })
      .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(MAX_TEXT)))
    post(TAG_REPLY, replyId(open?.sessionId ?: chatTitle), b)
  }

  fun clearReply(sessionId: String) = nm.cancel(TAG_REPLY, replyId(sessionId))

  /** [result] is the run's final answer (markdown), shown under the status when known. */
  fun cronFinished(server: ServerConfig, job: CronJob, runSessionId: String?, result: String? = null) {
    val open = OpenChat(server.id, runSessionId, job.profile.ifEmpty { "default" }, job.name)
    val id = (server.id + "/" + CronWatch.key(job)).hashCode()
    val status = AppLocale.wrap(context).getString(CronWatch.statusText(job.lastStatus))
    val head = if (job.lastStatus == "error" && !job.lastError.isNullOrBlank()) "$status · ${job.lastError}" else status
    val title = job.name.ifEmpty { job.id }
    // A result that opens with the job's own name as a heading starts after it: the title already says it.
    val reply = result?.let(::plainText)?.lineSequence()?.dropWhile { it.isBlank() || it.trim() == title }
      ?.joinToString("\n")?.trim()?.ifEmpty { null }
    val text = if (reply == null) head else "$head\n$reply"
    // The bot it belongs to, by name ("에스라 · 글쓰기"), as Telegram shows the sender.
    val source = listOf(server.name, names.label(server.id, job.profile)).filter { it.isNotEmpty() && it != "default" }.joinToString(" · ")
    history.record(
      AlertEntry(
        newId(), AlertEntry.KIND_CRON, title, text, source, System.currentTimeMillis(), job.lastStatus == "error",
        open.serverId, open.sessionId, open.profile, title,
      ),
    )
    // Collapsed, the result itself on one line (a list's items joined, not just its heading);
    // expanded, status then the result as written.
    val b = builder(open, id, title, reply?.let(::oneLine) ?: head)
      .setSubText(source.ifEmpty { null })
      .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(MAX_TEXT)))
    post(TAG_CRON, id, b)
  }

  /**
   * An alert a host job sent to Telegram around Hermes ([profile]'s bot), found in the server's
   * alert log or pushed through ntfy (docs/DECISIONS.md D-015). Tapping opens that bot's conversation.
   */
  fun botAlert(serverId: String, serverName: String, profile: String, text: String) {
    val title = names.label(serverId, profile)
    val body = plainText(text).ifEmpty { return }
    val id = (serverId + "/alert/" + body).hashCode()
    history.record(AlertEntry(newId(), AlertEntry.KIND_ALERT, title, body, serverName, System.currentTimeMillis(), false, serverId, null, profile, title))
    val open = OpenChat(serverId, null, profile, title)
    val b = builder(open, id, title, oneLine(body))
      .setSubText(serverName.ifEmpty { null })
      .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(MAX_TEXT)))
    post(TAG_ALERT, id, b)
  }

  /**
   * A message Hermes sent through ntfy (usually a cron delivery). Tapping opens the notification center.
   * Returns its notification-center entry's id, for [pushedFull] to replace that entry only.
   */
  fun pushed(msg: com.jeiel85.caduceus.push.PushMessage): String {
    val id = (msg.jobId ?: (msg.title.orEmpty() + msg.body)).hashCode()
    val title = msg.title ?: AppLocale.wrap(context).getString(R.string.notif_push_title)
    val body = plainText(msg.body).ifEmpty { AppLocale.wrap(context).getString(R.string.watch_cron_done) }
    val entry = newId()
    history.record(AlertEntry(entry, AlertEntry.KIND_PUSH, title, body, "", System.currentTimeMillis()))
    val b = builder(null, id, title, body).setStyle(NotificationCompat.BigTextStyle().bigText(body.take(MAX_TEXT)))
    post(TAG_PUSH, id, b)
    return entry
  }

  /**
   * Hermes said through ntfy that a chat turn ended (D-018) while the app has no socket. Shown at once
   * without the answer; [replied] later replaces it with the answer when the app can read it.
   */
  fun hookDone(open: OpenChat, bot: String, failed: Boolean) {
    val loc = AppLocale.wrap(context)
    val title = if (failed) loc.getString(R.string.notif_reply_failed) else loc.getString(R.string.notif_reply_title)
    val b = builder(open, replyId(open.sessionId ?: bot), title, loc.getString(R.string.notif_hook_open))
      .setSubText(bot.ifEmpty { null })
    post(TAG_REPLY, replyId(open.sessionId ?: bot), b)
  }

  /** Hermes waits for an approval or an answer in [open]'s chat; tapping opens it, where the card is shown. [prompt] is the server's redacted text. */
  fun inputNeeded(open: OpenChat, bot: String, clarify: Boolean, prompt: String, requestId: String) {
    val loc = AppLocale.wrap(context)
    val title = loc.getString(if (clarify) R.string.notif_hook_clarify else R.string.notif_hook_approval)
    val body = plainText(prompt).ifEmpty { loc.getString(R.string.notif_hook_open) }
    val id = ("input/" + requestId.ifEmpty { open.sessionId + body }).hashCode()
    val b = builder(open, id, title, oneLine(body))
      .setSubText(bot.ifEmpty { null })
      .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(MAX_TEXT)))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
    post(TAG_INPUT, id, b)
  }

  /**
   * An ntfy cron delivery whose full result the app has read: shown in place of Hermes' own text,
   * which ntfy cuts at 4096 characters (D-018). Replaces, without ringing again, the notification of
   * [PushMessage.jobId] and the notification-center entry [entryId] that [pushed] made for this
   * delivery (earlier runs keep theirs); tapping opens the bot's conversation.
   */
  fun pushedFull(msg: com.jeiel85.caduceus.push.PushMessage, entryId: String, open: OpenChat, source: String, full: String) {
    val jobId = msg.jobId ?: return
    val title = msg.title ?: open.title
    val body = plainText(full).ifEmpty { return }
    history.record(AlertEntry(entryId, AlertEntry.KIND_PUSH, title, body, source, System.currentTimeMillis(), false, open.serverId, open.sessionId, open.profile, title))
    val b = builder(open, jobId.hashCode(), title, oneLine(body), quiet = true)
      .setSubText(source.ifEmpty { null })
      .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(MAX_TEXT)))
    post(TAG_PUSH, jobId.hashCode(), b)
  }

  private fun replyId(key: String) = key.hashCode()

  private fun newId() = java.util.UUID.randomUUID().toString()

  /** [quiet]: an update of a notification already shown, which must not ring again; a new event rings. */
  private fun builder(open: OpenChat?, requestCode: Int, title: String, text: String, quiet: Boolean = false): NotificationCompat.Builder {
    val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    val tap = PendingIntent.getActivity(
      context, requestCode, open?.into(intent) ?: intent.putExtra(OpenChat.EXTRA_OPEN_CENTER, true),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return NotificationCompat.Builder(context, CHANNEL)
      .setSmallIcon(R.drawable.ic_stat_notify)
      .setContentTitle(title)
      .setContentText(text.lineSequence().firstOrNull().orEmpty().take(MAX_LINE))
      .setCategory(NotificationCompat.CATEGORY_MESSAGE)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setContentIntent(tap)
      .setOnlyAlertOnce(quiet)
      .setAutoCancel(true)
  }

  private fun post(tag: String, id: Int, b: NotificationCompat.Builder) {
    if (Build.VERSION.SDK_INT >= 33 &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    try {
      nm.notify(tag, id, b.build())
    } catch (_: SecurityException) {
      // Permission revoked between the check and the post: nothing to show.
    }
  }

  companion object {
    /** Plain text's lines on one line ("a · b · c"), list bullets dropped: a collapsed notification shows one line. */
    internal fun oneLine(text: String): String = text.lineSequence()
      .map { it.trim().replaceFirst(Regex("""^([-*+•]|\d+[.)])\s+"""), "") }
      .filter { it.isNotEmpty() }
      .joinToString(" · ")

    /** Markdown as a notification shows it: code fences, emphasis and link targets dropped. */
    internal fun plainText(md: String): String = md
      .replace(Regex("""(?m)^```.*\n?"""), "")
      .replace(Regex("""\[([^\]]+)]\((https?://[^)\s]+)\)"""), "$1")
      .replace(Regex("""(\*\*|__)(.+?)\1"""), "$2")
      .replace(Regex("""(?<![*\w])\*(?!\s)([^*\n]+?)\*(?!\w)"""), "$1")
      .replace("`", "")
      .replace(Regex("""(?m)^#{1,6}\s+"""), "")
      .replace(Regex("""\n{3,}"""), "\n\n")
      .trim()

    const val CHANNEL = "agent_activity"
    const val TAG_REPLY = "reply"
    const val TAG_CRON = "cron"
    const val TAG_PUSH = "push"
    const val TAG_ALERT = "alert"
    const val TAG_INPUT = "input"
    private const val DUPLICATE_MS = 2 * 60 * 1000L
    private const val MAX_TEXT = 1_000
    private const val MAX_LINE = 200
  }
}
