package com.jeiel85.caduceus.push

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jeiel85.caduceus.AppContainer
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.OpenChat
import com.jeiel85.caduceus.watch.CronWatch
import com.jeiel85.caduceus.watch.ServerLink
import java.util.concurrent.TimeUnit

/**
 * Fills in a notification that an ntfy message could only start (docs/DECISIONS.md D-018): a chat
 * answer whose text the event does not carry, a cron result ntfy cut at 4096 characters. It reads
 * the full text from the server with the saved sign-in and posts it over the first notification. If
 * the server cannot be reached the first notification simply stays.
 */
class PushDetailWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    val c = applicationContext.container
    val link = ServerLink(c.http, c.store, c.connection)
    return try {
      when (inputData.getString(KIND)) {
        KIND_REPLY -> reply(c, link)
        KIND_CRON -> cron(c, link)
        KIND_TASK -> task(c, link)
      }
      Result.success()
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (e: Exception) {
      // Offline, signed out, an older server: the first notification stays; one more try, then give up.
      if (runAttemptCount < 2) Result.retry() else Result.success()
    }
  }

  private suspend fun reply(c: AppContainer, link: ServerLink) {
    val server = c.store.get(inputData.getString(SERVER) ?: return) ?: return
    val session = inputData.getString(SESSION) ?: return
    val profile = inputData.getString(PROFILE)
    val bot = inputData.getString(BOT).orEmpty()
    val text = link.use(server) { it.lastReply(session, profile) }?.takeIf { it.isNotBlank() } ?: return
    // Opened since the event came (WorkManager may run this much later): the user is reading it, so it is only listed.
    c.activityNotifier.replied(
      OpenChat(server.id, session, profile, bot), bot, text, inputData.getBoolean(FAILED, false), show = !c.foreground.value, quiet = true,
    )
  }

  /** The cron run behind an ntfy delivery, read in full ([PushMessage.jobId] names the job). */
  private suspend fun cron(c: AppContainer, link: ServerLink) {
    val jobId = inputData.getString(JOB) ?: return
    val entry = inputData.getString(ENTRY) ?: return
    val shown = inputData.getString(BODY).orEmpty()
    val title = inputData.getString(TITLE)
    for (server in link.candidates()) {
      val found = link.use(server) { api ->
        val job = api.cronJobs().firstOrNull { it.id == jobId } ?: return@use null
        val run = api.cronRuns(job.id, 1, job.profile).firstOrNull()
        val session = run?.takeIf { it.isSession }?.sessionId
        val result = when {
          run == null -> null
          session != null -> api.lastReply(session, job.profile)
          else -> CronWatch.docText(run.preview)
        }
        Triple(job, session, result)
      } ?: continue
      val (job, session, result) = found
      val full = result?.let(ActivityNotifier::plainText)?.takeIf { it.isNotBlank() && !CronWatch.isSilence(it) }
      // The longer text: the app's when ntfy cut it (Hermes cuts long results and drops files). Either
      // way the alert is shown again, quietly, under the job's bot, now that the app knows which it is.
      val text = full?.takeIf { it.length > ActivityNotifier.plainText(shown).length } ?: shown
      if (text.isBlank()) return
      c.activityNotifier.pushedFull(
        PushMessage(title ?: job.name, shown, jobId), entry, OpenChat(server.id, session, job.profile.ifEmpty { "default" }, job.name), server.name, text,
      )
      return
    }
  }

  /**
   * A kanban card an ntfy hook named (D-022): read it and tell what it says now. A card that moved on
   * meanwhile (answered, archived, the user's own card done) is not told; the 15-minute check and this
   * share [RecentAlerts] keys, so the same news rings once.
   */
  private suspend fun task(c: AppContainer, link: ServerLink) {
    val server = c.store.get(inputData.getString(SERVER) ?: return) ?: return
    val taskId = inputData.getString(TASK) ?: return
    val card = try {
      link.use(server) { com.jeiel85.caduceus.data.net.KanbanApi(it).task(taskId).task }
    } catch (e: com.jeiel85.caduceus.data.net.ApiException) {
      // Deleted, or on a board other than the current one: nothing the app can open.
      if (e.code == 404) return else throw e
    } ?: return
    val kind = com.jeiel85.caduceus.watch.KanbanWatch.kindOf(card) ?: return
    val alert = com.jeiel85.caduceus.watch.KanbanWatch.Alert(card, kind)
    if (!c.recentAlerts.claim(com.jeiel85.caduceus.watch.KanbanWatch.alertKey(server.id, alert))) return
    if (c.foreground.value) return
    c.activityNotifier.task(server.id, server.name, alert)
  }

  companion object {
    private const val KIND = "kind"
    private const val KIND_REPLY = "reply"
    private const val KIND_CRON = "cron"
    private const val KIND_TASK = "task"
    private const val TASK = "task_id"
    private const val SERVER = "server"
    private const val SESSION = "session"
    private const val PROFILE = "profile"
    private const val BOT = "bot"
    private const val FAILED = "failed"
    private const val JOB = "job"
    private const val ENTRY = "entry"
    private const val BODY = "body"
    private const val TITLE = "title"

    /** WorkManager's input data is capped at 10 KB. */
    private const val MAX_BODY = 4_000

    /** Reads the answer of [sessionId] and replaces the "answer is ready" notification with it. */
    fun fillReply(context: Context, serverId: String, sessionId: String, profile: String, bot: String, failed: Boolean) = enqueue(
      context,
      Data.Builder().putString(KIND, KIND_REPLY).putString(SERVER, serverId).putString(SESSION, sessionId)
        .putString(PROFILE, profile).putString(BOT, bot).putBoolean(FAILED, failed).build(),
    )

    /** Reads cron job [jobId]'s latest result in full when ntfy's copy ([body], notification-center entry [entryId]) may be cut. */
    fun fillCron(context: Context, jobId: String, entryId: String, title: String?, body: String) = enqueue(
      context,
      Data.Builder().putString(KIND, KIND_CRON).putString(JOB, jobId).putString(ENTRY, entryId).putString(TITLE, title)
        .putString(BODY, body.take(MAX_BODY)).build(),
    )

    /** Reads kanban card [taskId] on [serverId] and shows what it says (an ntfy hook named it, D-022). */
    fun fillTask(context: Context, serverId: String, taskId: String) = enqueue(
      context, Data.Builder().putString(KIND, KIND_TASK).putString(SERVER, serverId).putString(TASK, taskId).build(),
    )

    private fun enqueue(context: Context, data: Data) {
      val request = OneTimeWorkRequestBuilder<PushDetailWorker>()
        .setInputData(data)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
        .build()
      // The notification is already up: failing to schedule the fill-in must never lose it.
      // The same event delivered twice (ntfy redelivers) reads once. The body is ntfy's copy, not part of what to read.
      val name = "push-detail:" + data.keyValueMap.filterKeys { it != BODY }.toSortedMap().toString().hashCode()
      runCatching { WorkManager.getInstance(context).enqueueUniqueWork(name, androidx.work.ExistingWorkPolicy.KEEP, request) }
        .onFailure { android.util.Log.w("PushDetailWorker", "fill-in not scheduled: ${it.javaClass.simpleName}") }
    }
  }
}
