package com.jeiel85.caduceus.ui.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.jeiel85.caduceus.MainActivity
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.store.BotAvatars
import com.jeiel85.caduceus.data.store.BotNames
import com.jeiel85.caduceus.ui.BotLook
import com.jeiel85.caduceus.watch.CronWatch

/**
 * What a tapped notification opens: a kanban card ([taskId], D-022), a bot's conversation ([profile],
 * docs/DECISIONS.md D-016), or one stored session when the bot is unknown.
 */
data class OpenChat(val serverId: String, val sessionId: String?, val profile: String?, val title: String, val taskId: String? = null) {
  fun into(intent: Intent): Intent = intent
    .putExtra(EXTRA_SERVER, serverId).putExtra(EXTRA_SESSION, sessionId)
    .putExtra(EXTRA_PROFILE, profile).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_TASK, taskId)

  companion object {
    private const val EXTRA_SERVER = "open_server"
    private const val EXTRA_SESSION = "open_session"
    private const val EXTRA_PROFILE = "open_profile"
    private const val EXTRA_TITLE = "open_title"
    private const val EXTRA_TASK = "open_task"

    fun from(intent: Intent?): OpenChat? {
      val server = intent?.getStringExtra(EXTRA_SERVER)?.ifEmpty { null } ?: return null
      val session = intent.getStringExtra(EXTRA_SESSION)?.ifEmpty { null }
      val profile = intent.getStringExtra(EXTRA_PROFILE)?.ifEmpty { null }
      val task = intent.getStringExtra(EXTRA_TASK)?.ifEmpty { null }
      if (session == null && profile == null && task == null) return null
      return OpenChat(server, session, profile, intent.getStringExtra(EXTRA_TITLE).orEmpty(), task)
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
 *
 * Whatever a bot said is shown as a message from that bot, as Telegram does: its name as the title, its
 * picture ([BotAvatars], else its initial) on the left, and on Android 11+ a conversation shortcut per
 * bot so the alert sits in the "conversations" section (docs/DECISIONS.md D-021).
 */
class ActivityNotifier(
  private val context: Context,
  private val history: AlertHistory,
  private val names: BotNames,
  private val avatars: BotAvatars = BotAvatars(java.io.File(context.filesDir, "bot_avatars")),
) {
  private val nm = NotificationManagerCompat.from(context)

  init {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val ch = NotificationChannel(CHANNEL, AppLocale.wrap(context).getString(R.string.notif_activity_channel), NotificationManager.IMPORTANCE_DEFAULT)
      ch.description = AppLocale.wrap(context).getString(R.string.notif_activity_channel_desc)
      context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }
    InputNotifier.createChannel(context)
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
    val message = headed(if (failed) title else null, body)
    val b = fromBot(open?.serverId, open?.profile, chatTitle, open, replyId(open?.sessionId ?: chatTitle), message, quiet = quiet || again)
    post(TAG_REPLY, replyId(open?.sessionId ?: chatTitle), b)
  }

  fun clearReply(sessionId: String) = nm.cancel(TAG_REPLY, replyId(sessionId))

  /** Task alerts were turned off: the ones already up go too, like the baselines. */
  fun clearTasks() {
    val system = context.getSystemService(android.app.NotificationManager::class.java)
    system.activeNotifications.filter { it.tag == TAG_TASK }.forEach { nm.cancel(it.tag, it.id) }
  }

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
    val source = source(server.name, server.id, job.profile)
    history.record(
      AlertEntry(
        newId(), AlertEntry.KIND_CRON, title, text, source, System.currentTimeMillis(), job.lastStatus == "error",
        open.serverId, open.sessionId, open.profile, title,
      ),
    )
    // From the job's bot: the job's name in bold, then the result as written. "Run finished" only
    // says something when there is no result; a failed or undelivered run keeps its status line.
    val ok = CronWatch.statusText(job.lastStatus) == R.string.watch_cron_done
    val message = headed(title, if (ok && reply != null) reply else text)
    val b = fromBot(server.id, open.profile, title, open, id, message, whenMs = runTime(job.lastRunAt))
      .setSubText(server.name.ifEmpty { null })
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
    val b = fromBot(serverId, profile, title, open, id, body)
      .setSubText(serverName.ifEmpty { null })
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
    val message = if (failed) headed(loc.getString(R.string.notif_reply_failed), loc.getString(R.string.notif_hook_open))
    else loc.getString(R.string.notif_hook_replied)
    val b = fromBot(open.serverId, open.profile, bot, open, replyId(open.sessionId ?: bot), message)
    post(TAG_REPLY, replyId(open.sessionId ?: bot), b)
  }

  /** Hermes waits for an approval or an answer in [open]'s chat; tapping opens it, where the card is shown. [prompt] is the server's redacted text. */
  fun inputNeeded(open: OpenChat, bot: String, clarify: Boolean, prompt: String, requestId: String) {
    val loc = AppLocale.wrap(context)
    val title = loc.getString(if (clarify) R.string.notif_hook_clarify else R.string.notif_hook_approval)
    val body = plainText(prompt).ifEmpty { loc.getString(R.string.notif_hook_open) }
    val id = ("input/" + requestId.ifEmpty { open.sessionId + body }).hashCode()
    // On the approvals channel, which rings as a heads-up alert: the bot is waiting.
    val b = fromBot(open.serverId, open.profile, bot, open, id, headed(title, body), channel = InputNotifier.CHANNEL)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
    post(TAG_INPUT, id, b)
  }

  /**
   * An ntfy cron delivery whose full result the app has read: shown in place of Hermes' own text,
   * which ntfy cuts at 4096 characters (D-018). Replaces, without ringing again, the notification of
   * [PushMessage.jobId] and the notification-center entry [entryId] that [pushed] made for this
   * delivery (earlier runs keep theirs); tapping opens the bot's conversation.
   */
  fun pushedFull(msg: com.jeiel85.caduceus.push.PushMessage, entryId: String, open: OpenChat, serverName: String, full: String) {
    val jobId = msg.jobId ?: return
    val title = msg.title ?: open.title
    val body = plainText(full).ifEmpty { return }
    val source = source(serverName, open.serverId, open.profile)
    history.record(AlertEntry(entryId, AlertEntry.KIND_PUSH, title, body, source, System.currentTimeMillis(), false, open.serverId, open.sessionId, open.profile, title))
    val b = fromBot(open.serverId, open.profile, title, open, jobId.hashCode(), headed(title, body), quiet = true)
      .setSubText(serverName.ifEmpty { null })
    post(TAG_PUSH, jobId.hashCode(), b)
  }

  /**
   * A kanban card a bot finished, asked about or stopped (D-022), from the 15-minute check or an ntfy
   * hook. One notification per card, replaced as it moves on; tapping opens the card. A question rings
   * as a heads-up alert with "Reply", which answers the bot and resumes the card without opening the app.
   */
  fun task(serverId: String, serverName: String, a: com.jeiel85.caduceus.watch.KanbanWatch.Alert) {
    val t = a.task
    val loc = AppLocale.wrap(context)
    val kind = a.kind
    val asked = kind == com.jeiel85.caduceus.watch.KanbanWatch.Kind.ASKED
    val status = loc.getString(
      when (kind) {
        com.jeiel85.caduceus.watch.KanbanWatch.Kind.ASKED -> R.string.notif_task_asked
        com.jeiel85.caduceus.watch.KanbanWatch.Kind.STOPPED -> R.string.notif_task_stopped
        com.jeiel85.caduceus.watch.KanbanWatch.Kind.DONE -> R.string.notif_task_done
      },
    )
    val said = com.jeiel85.caduceus.watch.KanbanWatch.text(a)?.let(::plainText)?.ifEmpty { null }
    // A question or a result reads as the bot's own words; a stop keeps its status so it is not mistaken for one.
    val body = when {
      said == null -> status
      kind == com.jeiel85.caduceus.watch.KanbanWatch.Kind.STOPPED -> "$status · $said"
      else -> said
    }
    val profile = t.assignee?.ifEmpty { null }
    val open = OpenChat(serverId, null, profile, t.title, taskId = t.id)
    val title = t.title.ifEmpty { t.id }
    history.record(
      AlertEntry(
        newId(), AlertEntry.KIND_TASK, title, body, source(serverName, serverId, profile), System.currentTimeMillis(),
        kind == com.jeiel85.caduceus.watch.KanbanWatch.Kind.STOPPED, serverId, null, profile, title, taskId = t.id,
      ),
    )
    val id = taskNotificationId(serverId, t.id)
    val b = fromBot(serverId, profile, title, open, id, headed(title, body), channel = if (asked) InputNotifier.CHANNEL else CHANNEL)
      .setSubText(serverName.ifEmpty { null })
    if (asked) {
      b.setPriority(NotificationCompat.PRIORITY_HIGH)
      TaskReply.action(context, serverId, t.id, profile, title, t.latestSummary)?.let(b::addAction)
    }
    post(TAG_TASK, id, b)
  }

  /** "Reply" was just used: the answer is on its way ([TaskReplyWorker] posts how it went). */
  fun taskReplying(serverId: String, taskId: String, profile: String?, title: String, text: String) {
    val loc = AppLocale.wrap(context)
    val open = OpenChat(serverId, null, profile, title, taskId = taskId)
    val id = taskNotificationId(serverId, taskId)
    val b = fromBot(serverId, profile, title, open, id, headed(title, loc.getString(R.string.notif_task_reply_sending, text.take(MAX_LINE))), quiet = true)
    post(TAG_TASK, id, b)
  }

  /** After "Reply" on a question: what became of the answer, posted quietly over the question's notification. */
  fun taskReplied(serverId: String, taskId: String, profile: String?, title: String, sent: Boolean, detail: String? = null) {
    val loc = AppLocale.wrap(context)
    val body = if (sent) loc.getString(R.string.notif_task_reply_sent) else loc.getString(R.string.notif_task_reply_failed, detail.orEmpty()).trim()
    val open = OpenChat(serverId, null, profile, title, taskId = taskId)
    val id = taskNotificationId(serverId, taskId)
    val b = fromBot(serverId, profile, title, open, id, headed(title, body), quiet = true)
    // Sent: nothing more to do here; not sent: left up so the user sees it and opens the card.
    if (sent) b.setTimeoutAfter(SENT_TIMEOUT_MS)
    post(TAG_TASK, id, b)
  }

  private fun taskNotificationId(serverId: String, taskId: String) = ("task/$serverId/$taskId").hashCode()

  /** [serverId] is gone from this phone: its bots' pictures and conversation shortcuts go too. */
  fun forgetServer(serverId: String) {
    avatars.forget(serverId)
    runCatching {
      val ids = ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id }.filter { it.startsWith(shortcutPrefix(serverId)) }
      if (ids.isNotEmpty()) {
        ShortcutManagerCompat.removeDynamicShortcuts(context, ids)
        // Also the copies Android keeps for conversations (API 30+).
        ShortcutManagerCompat.removeLongLivedShortcuts(context, ids)
      }
    }
  }

  /** The bot an alert belongs to, by name, after its server ("hermes-a1 · 에스라 · 글쓰기"), for the notification center. */
  private fun source(serverName: String, serverId: String, profile: String?): String =
    listOf(serverName, names.label(serverId, profile)).filter { it.isNotEmpty() && it != "default" }.joinToString(" · ")

  /** What the app calls [profile]'s bot; "Hermes" for the unnamed default profile. */
  private fun botName(serverId: String, profile: String): String =
    names.label(serverId, profile).takeIf { it.isNotEmpty() && it != "default" } ?: AppLocale.wrap(context).getString(R.string.notif_push_title)

  /**
   * A notification that shows [message] as said by [profile]'s bot on [serverId] (or, when the bot is
   * unknown, by [fallbackName]): MessagingStyle with the bot as the sender, its face, and its
   * conversation shortcut. Collapsed, Android shows the message's first line (for a cron run, the job's name).
   */
  private fun fromBot(
    serverId: String?, profile: String?, fallbackName: String, open: OpenChat?, requestCode: Int,
    message: CharSequence,
    whenMs: Long = System.currentTimeMillis(), quiet: Boolean = false, channel: String = CHANNEL,
  ): NotificationCompat.Builder {
    val bot = if (serverId != null && !profile.isNullOrEmpty()) serverId to profile else null
    val name = bot?.let { botName(it.first, it.second) }
      ?: fallbackName.ifEmpty { AppLocale.wrap(context).getString(R.string.notif_push_title) }
    val face = bot?.let { avatars.get(it.first, it.second) }?.let(::round) ?: initialFace(name, bot?.second ?: name)
    val icon = IconCompat.createWithBitmap(face)
    val sender = Person.Builder().setName(name).setIcon(icon).setBot(true)
      .setKey(bot?.let { "${it.first}/${it.second}" } ?: "chat/$name").build()
    val me = Person.Builder().setName(AppLocale.wrap(context).getString(R.string.notif_me)).build()
    val style = NotificationCompat.MessagingStyle(me).setGroupConversation(false)
      .addMessage(clip(message), whenMs, sender)
    val b = builder(open, requestCode, name, message.toString(), quiet, channel)
      .setStyle(style)
      .setLargeIcon(face)
      .setWhen(whenMs)
    bot?.let { conversation(it.first, it.second, name, sender, icon) }?.let(b::setShortcutId)
    return b
  }

  /**
   * The bot's conversation shortcut (long-lived, with the bot as its person), which Android 11+ needs to
   * show an alert as a conversation with the bot's picture; tapping it opens the bot's chat. Pushed again
   * with each alert, so a new name or picture follows; null when the launcher refuses it.
   */
  private fun conversation(serverId: String, profile: String, name: String, bot: Person, icon: IconCompat): String? {
    val id = shortcutPrefix(serverId) + profile
    val intent = OpenChat(serverId, null, profile, name).into(
      Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    )
    val shortcut = ShortcutInfoCompat.Builder(context, id)
      .setShortLabel(name).setLongLabel(name).setIcon(icon).setIntent(intent)
      .setLongLived(true).setPerson(bot)
      .build()
    return runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut); id }.getOrNull()
  }

  private fun shortcutPrefix(serverId: String) = "bot/$serverId/"

  /** [message] cut to what a notification keeps, its spans (the bold first line) intact. */
  private fun clip(message: CharSequence): CharSequence = if (message.length <= MAX_TEXT) message else message.subSequence(0, MAX_TEXT)

  /** When the run behind a cron alert ended, else now (a 15-minute check may find it late). */
  private fun runTime(lastRunAt: String?): Long {
    val now = System.currentTimeMillis()
    val t = lastRunAt?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: return now
    return t.coerceAtMost(now)
  }

  /** [b] cut into a circle, [FACE] pixels across. */
  private fun round(b: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(FACE, FACE, Bitmap.Config.ARGB_8888)
    val side = minOf(b.width, b.height).toFloat()
    val scale = FACE / side
    val shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
      setLocalMatrix(android.graphics.Matrix().apply {
        setScale(scale, scale)
        postTranslate(-(b.width - side) / 2 * scale, -(b.height - side) / 2 * scale)
      })
    }
    Canvas(out).drawCircle(FACE / 2f, FACE / 2f, FACE / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader })
    return out
  }

  /** A bot without a picture: the first letter of [name] on [key]'s colour, as in the app's bot list. */
  private fun initialFace(name: String, key: String): Bitmap {
    val out = Bitmap.createBitmap(FACE, FACE, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawCircle(FACE / 2f, FACE / 2f, FACE / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BotLook.color(key) })
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = android.graphics.Color.WHITE
      textSize = FACE * 0.45f
      textAlign = Paint.Align.CENTER
      typeface = Typeface.DEFAULT_BOLD
    }
    c.drawText(BotLook.initial(name), FACE / 2f, FACE / 2f - (text.descent() + text.ascent()) / 2, text)
    return out
  }

  private fun replyId(key: String) = key.hashCode()

  private fun newId() = java.util.UUID.randomUUID().toString()

  /** [quiet]: an update of a notification already shown, which must not ring again; a new event rings. */
  private fun builder(open: OpenChat?, requestCode: Int, title: String, text: String, quiet: Boolean = false, channel: String = CHANNEL): NotificationCompat.Builder {
    val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    val tap = PendingIntent.getActivity(
      context, requestCode, open?.into(intent) ?: intent.putExtra(OpenChat.EXTRA_OPEN_CENTER, true),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return NotificationCompat.Builder(context, channel)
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
    /** [head] in bold on its own line above [body] (either may be missing). */
    internal fun headed(head: String?, body: String): CharSequence {
      if (head.isNullOrEmpty()) return body
      val s = SpannableStringBuilder(head)
      s.setSpan(StyleSpan(Typeface.BOLD), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
      if (body.isNotEmpty()) s.append('\n').append(body)
      return s
    }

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
    /**
     * Not [InputNotifier.TAG]: app start clears that tag (the live socket's requests die with the process),
     * while an ntfy approval or question stays answerable (tapping it reopens the chat with its open requests).
     */
    const val TAG_INPUT = "hook_input"
    const val TAG_TASK = "task"
    /** A sent answer's confirmation goes away by itself after this long. */
    private const val SENT_TIMEOUT_MS = 8_000L
    private const val DUPLICATE_MS = 2 * 60 * 1000L
    private const val MAX_TEXT = 1_000
    private const val MAX_LINE = 200
    /** A bot's face in pixels: a conversation avatar is 48 dp at most (xxxhdpi 192). */
    private const val FACE = 192
  }
}
