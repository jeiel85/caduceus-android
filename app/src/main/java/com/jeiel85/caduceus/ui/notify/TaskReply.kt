package com.jeiel85.caduceus.ui.notify

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jeiel85.caduceus.AppLocale
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.net.ApiException
import com.jeiel85.caduceus.data.net.KanbanApi
import com.jeiel85.caduceus.watch.ServerLink
import java.util.concurrent.TimeUnit

/**
 * "Reply" on a kanban question (D-022): the typed answer becomes the card's comment and the card goes
 * back to ready, as "Send and resume" does in the app. It runs from a notification while the app may
 * be closed, so it signs in with the saved credentials ([ServerLink]); servers behind an SSH tunnel
 * get no Reply button (the background never opens a tunnel).
 */
object TaskReply {
  const val KEY_TEXT = "task_reply_text"
  private const val EXTRA_SERVER = "task_server"
  private const val EXTRA_TASK = "task_id"
  private const val EXTRA_PROFILE = "task_profile"
  private const val EXTRA_TITLE = "task_title"
  private const val EXTRA_QUESTION = "task_question"

  /** The notification action, or null when this server cannot be answered from the background. */
  fun action(context: Context, serverId: String, taskId: String, profile: String?, title: String, question: String?): NotificationCompat.Action? {
    if (context.container.store.get(serverId)?.ssh != null) return null
    // The question it answers ([KanbanApi.questionKey]): a card that has moved on since is not resumed.
    val intent = Intent(context, TaskReplyReceiver::class.java)
      .putExtra(EXTRA_SERVER, serverId).putExtra(EXTRA_TASK, taskId).putExtra(EXTRA_PROFILE, profile).putExtra(EXTRA_TITLE, title)
      .putExtra(EXTRA_QUESTION, KanbanApi.questionKey(question))
    // RemoteInput fills the intent in, so it must be mutable (API 31+ asks for that explicitly).
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
    val pending = PendingIntent.getBroadcast(context, ("reply/$serverId/$taskId").hashCode(), intent, flags)
    val label = AppLocale.wrap(context).getString(R.string.notif_task_reply)
    val input = RemoteInput.Builder(KEY_TEXT).setLabel(AppLocale.wrap(context).getString(R.string.tasks_input_answer)).build()
    return NotificationCompat.Action.Builder(R.drawable.ic_stat_notify, label, pending)
      .addRemoteInput(input)
      .setAllowGeneratedReplies(false)
      .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
      .setShowsUserInterface(false)
      .build()
  }

  internal data class Request(val serverId: String, val taskId: String, val profile: String?, val title: String, val text: String, val question: String? = null)

  internal fun request(intent: Intent): Request? {
    val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString()?.trim()?.ifEmpty { null } ?: return null
    val server = intent.getStringExtra(EXTRA_SERVER) ?: return null
    val task = intent.getStringExtra(EXTRA_TASK) ?: return null
    return Request(server, task, intent.getStringExtra(EXTRA_PROFILE), intent.getStringExtra(EXTRA_TITLE).orEmpty(), text, intent.getStringExtra(EXTRA_QUESTION))
  }

  internal fun enqueue(context: Context, r: Request) {
    val data = Data.Builder().putString(EXTRA_SERVER, r.serverId).putString(EXTRA_TASK, r.taskId)
      .putString(EXTRA_PROFILE, r.profile).putString(EXTRA_TITLE, r.title).putString(KEY_TEXT, r.text.take(MAX_TEXT))
      .putString(EXTRA_QUESTION, r.question).build()
    val work = OneTimeWorkRequestBuilder<TaskReplyWorker>()
      .setInputData(data)
      .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
      .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
      .build()
    WorkManager.getInstance(context).enqueue(work)
  }

  internal fun read(data: Data): Request? {
    val server = data.getString(EXTRA_SERVER) ?: return null
    val task = data.getString(EXTRA_TASK) ?: return null
    val text = data.getString(KEY_TEXT)?.ifEmpty { null } ?: return null
    return Request(server, task, data.getString(EXTRA_PROFILE), data.getString(EXTRA_TITLE).orEmpty(), text, data.getString(EXTRA_QUESTION))
  }

  /** WorkManager's input data is capped at 10 KB. */
  private const val MAX_TEXT = 4_000
}

/** Receives "Reply" on a question notification (not exported) and hands the answer to [TaskReplyWorker]. */
class TaskReplyReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val r = TaskReply.request(intent) ?: return
    val notifier = context.container.activityNotifier
    // Posted before the work is queued: the system shows a spinner on the reply field until the
    // notification is posted again, and a fast worker's "Sent" must not be covered by "Sending".
    notifier.taskReplying(r.serverId, r.taskId, r.profile, r.title, r.text)
    try {
      TaskReply.enqueue(context, r)
    } catch (e: Exception) {
      notifier.taskReplied(r.serverId, r.taskId, r.profile, r.title, sent = false, detail = e.javaClass.simpleName)
    }
  }
}

/**
 * Sends a [TaskReply] with [KanbanApi.answerOnce]: comment, then back to ready, only while the card
 * still asks the question the notification showed. It checks the card first, so a retry after a lost
 * response or a late run (it waits for a network) never posts twice or resumes a card that moved on.
 */
class TaskReplyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    val r = TaskReply.read(inputData) ?: return Result.success()
    val c = applicationContext.container
    val server = c.store.get(r.serverId)
    if (server == null) {
      c.activityNotifier.taskReplied(r.serverId, r.taskId, r.profile, r.title, sent = false)
      return Result.success()
    }
    return try {
      val outcome = ServerLink(c.http, c.store, c.connection).use(server) { api -> KanbanApi(api).answerOnce(r.taskId, r.text, r.question) }
      when (outcome) {
        null -> {
          // Signed out or unreachable: retry a little, then say so; the answer is not lost silently.
          if (runAttemptCount < 2) return Result.retry()
          c.activityNotifier.taskReplied(r.serverId, r.taskId, r.profile, r.title, sent = false)
        }
        KanbanApi.Answered.SENT, KanbanApi.Answered.ALREADY_SENT ->
          c.activityNotifier.taskReplied(r.serverId, r.taskId, r.profile, r.title, sent = true)
        KanbanApi.Answered.MOVED_ON -> c.activityNotifier.taskReplied(
          r.serverId, r.taskId, r.profile, r.title, sent = false,
          detail = com.jeiel85.caduceus.AppLocale.wrap(applicationContext).getString(R.string.notif_task_reply_stale),
        )
      }
      Result.success()
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (e: ApiException) {
      // The server refused (the card moved on, was deleted): retrying will not help.
      c.activityNotifier.taskReplied(r.serverId, r.taskId, r.profile, r.title, sent = false, detail = e.message)
      Result.success()
    } catch (e: Exception) {
      if (runAttemptCount < 2) return Result.retry()
      c.activityNotifier.taskReplied(r.serverId, r.taskId, r.profile, r.title, sent = false, detail = e.javaClass.simpleName)
      Result.success()
    }
  }
}
