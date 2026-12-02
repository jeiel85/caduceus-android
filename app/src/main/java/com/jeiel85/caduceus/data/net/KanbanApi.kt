package com.jeiel85.caduceus.data.net

import com.jeiel85.caduceus.data.model.KanbanBoard
import com.jeiel85.caduceus.data.model.KanbanComment
import com.jeiel85.caduceus.data.model.KanbanDetail
import com.jeiel85.caduceus.data.model.KanbanEvent
import com.jeiel85.caduceus.data.model.KanbanLink
import com.jeiel85.caduceus.data.model.KanbanRun
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.KanbanWorkflow
import org.json.JSONObject

/**
 * The kanban dashboard plugin's REST routes (`/api/plugins/kanban/`, plugins/kanban/dashboard/
 * plugin_api.py in Hermes v0.23.4). They sit behind the same auth middleware as the other `/api/` routes, so the
 * app's bearer token works. Every call acts on the server's current board. Blocking: call from
 * Dispatchers.IO.
 *
 * The verbs below hide two server rules (docs/DECISIONS.md D-020):
 * - a card without parents in `todo` is promoted to `ready` by the next dispatcher tick, and an
 *   unassigned `ready` card is dispatched when `kanban.default_assignee` is set, so a card that
 *   should wait (held, or the user's own) is parked in `scheduled`, which nothing dispatches;
 * - finishing a card by hand needs evidence (a non-empty result or summary), and `done` is not a
 *   move from `todo`/`triage`/`scheduled`, so [complete] goes through `ready` first.
 */
class KanbanApi(private val api: HermesApi) {

  fun board(): KanbanBoard = parseKanbanBoard(api.get("$BASE/board"))

  fun task(id: String): KanbanDetail = parseKanbanDetail(api.get("$BASE/tasks/" + api.enc(id)))

  fun workflow(): KanbanWorkflow = parseKanbanWorkflow(api.get("$BASE/workflow"))

  /**
   * New card. With a bot and [start] it is `ready` and runs at the next tick (within a minute).
   * Otherwise it is created unassigned and parked in `scheduled` before the bot is set, so it
   * never runs until [start].
   */
  fun create(title: String, body: String?, assignee: String?, start: Boolean): KanbanTask {
    val payload = JSONObject().put("title", title.trim())
    body?.trim()?.takeIf { it.isNotEmpty() }?.let { payload.put("body", it) }
    if (start && !assignee.isNullOrBlank()) {
      payload.put("assignee", assignee)
      return parseCreated(api.post("$BASE/tasks", payload))
    }
    val created = parseCreated(api.post("$BASE/tasks", payload))
    return try {
      val parked = setStatus(created.id, KanbanStatus.SCHEDULED)
      if (assignee.isNullOrBlank()) parked else assign(parked, assignee)
    } catch (e: Exception) {
      // Half made: it may sit where the dispatcher takes cards from, and a second try would add another.
      // Taken back, so a failed create leaves nothing behind.
      runCatching { delete(created.id) }.onFailure(e::addSuppressed)
      throw e
    }
  }

  fun comment(id: String, body: String) {
    api.post("$BASE/tasks/" + api.enc(id) + "/comments", JSONObject().put("body", body.trim()).put("author", AUTHOR))
  }

  /** A blocked card's answer: the comment, then back to `ready` so its bot picks it up again. */
  fun answer(id: String, body: String): KanbanTask {
    comment(id, body)
    return setStatus(id, KanbanStatus.READY)
  }

  enum class Answered { SENT, ALREADY_SENT, MOVED_ON }

  /**
   * An answer sent from a notification (D-022), safe to run late and to retry: it reads the card
   * first and acts only while the card is still blocked on the question the notification showed
   * ([question] matches by [questionKey]); a comment with the same text, posted since that block,
   * is not posted again. So a retry after a lost response neither duplicates the comment nor resumes
   * a card that has moved on (answered elsewhere, done, running again).
   */
  fun answerOnce(id: String, body: String, question: String?): Answered {
    val d = task(id)
    val text = body.trim()
    val blockedAt = d.events.lastOrNull { it.kind == "blocked" }?.createdAt ?: 0L
    val posted = d.comments.any { it.author == AUTHOR && it.body.trim() == text && it.createdAt >= blockedAt }
    val same = d.task.status == KanbanStatus.BLOCKED && (question == null || questionKey(d.task.latestSummary) == question)
    if (!same) return if (posted) Answered.ALREADY_SENT else Answered.MOVED_ON
    if (!posted) comment(id, text)
    setStatus(id, KanbanStatus.READY)
    return Answered.SENT
  }

  /** Lets a held, waiting or blocked card run (`ready`; a card with open parents lands in `todo`). */
  fun start(id: String): KanbanTask = setStatus(id, KanbanStatus.READY)

  /** Parks a card so no bot takes it. */
  fun hold(id: String): KanbanTask = setStatus(id, KanbanStatus.SCHEDULED)

  /** Marks [task] done by hand; [note] is the evidence the server asks for. */
  fun complete(task: KanbanTask, note: String): KanbanTask {
    val viaReady = task.status in NOT_DIRECTLY_DONE
    if (viaReady) setStatus(task.id, KanbanStatus.READY)
    return try {
      patch(task.id, JSONObject().put("status", KanbanStatus.DONE).put("summary", note.trim()))
    } catch (e: Exception) {
      // Not finished after all: out of `ready` again, where a bot would start it. Back where it was,
      // or parked when the server does not allow that move.
      if (viaReady) {
        runCatching { setStatus(task.id, task.status) }.recoverCatching { setStatus(task.id, KanbanStatus.SCHEDULED) }.onFailure(e::addSuppressed)
      }
      throw e
    }
  }

  /**
   * Sets the bot; null makes it the user's own card. An own card must not be dispatchable (with
   * `kanban.default_assignee` set, an unassigned `ready` card runs as that profile, and a `todo`
   * one becomes `ready` once its parents finish), so a queued card is parked in `scheduled` first,
   * as [create] does. A running card cannot be reassigned (409).
   */
  fun assign(task: KanbanTask, profile: String?): KanbanTask {
    if (profile.isNullOrBlank() && task.status in DISPATCHABLE) setStatus(task.id, KanbanStatus.SCHEDULED)
    return patch(task.id, JSONObject().put("assignee", profile.orEmpty()))
  }

  fun archive(id: String): KanbanTask = setStatus(id, KanbanStatus.ARCHIVED)

  fun delete(id: String) { api.delete("$BASE/tasks/" + api.enc(id)) }

  private fun setStatus(id: String, status: String): KanbanTask = patch(id, JSONObject().put("status", status))

  private fun patch(id: String, body: JSONObject): KanbanTask =
    parseCreated(api.patch("$BASE/tasks/" + api.enc(id), body))

  private fun parseCreated(body: String): KanbanTask =
    JSONObject(body).optJSONObject("task")?.let(::parseKanbanTask) ?: throw ApiException("The server returned no task", 0)

  companion object {
    const val BASE = "/api/plugins/kanban"
    /** Comment author the board shows for what the user typed in the app. */
    const val AUTHOR = "caduceus"

    /**
     * Identifies a bot's question by its first 100 characters (the board's summary is a 200-character
     * preview, the detail's is whole), so a notification can tell whether the card still asks it.
     */
    fun questionKey(text: String?): String? =
      text?.trim()?.ifEmpty { null }?.take(100)?.hashCode()?.toUInt()?.toString(16)
    private val NOT_DIRECTLY_DONE = setOf(KanbanStatus.TODO, KanbanStatus.TRIAGE, KanbanStatus.SCHEDULED)
    /** Statuses the dispatcher (or a promotion into `ready`) can take a card from. */
    private val DISPATCHABLE = setOf(KanbanStatus.READY, KanbanStatus.TODO, KanbanStatus.TRIAGE)
  }
}

internal fun parseKanbanBoard(body: String): KanbanBoard {
  val o = JSONObject(body)
  val tasks = o.optJSONArray("columns").objects().flatMap { c -> c.optJSONArray("tasks").objects().map(::parseKanbanTask) }
  val assignees = o.optJSONArray("assignees")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } }.orEmpty()
  return KanbanBoard(tasks, assignees, o.optLong("latest_event_id"))
}

internal fun parseKanbanTask(o: JSONObject): KanbanTask {
  val links = o.optJSONObject("link_counts")
  val progress = o.optJSONObject("progress")?.let { it.optInt("done") to it.optInt("total") }
  return KanbanTask(
    id = o.optString("id"), title = o.optString("title"), body = o.optStringOrNull("body").orEmpty(),
    assignee = o.optStringOrNull("assignee"), status = o.optString("status"), priority = o.optInt("priority"),
    createdBy = o.optStringOrNull("created_by").orEmpty(), createdAt = o.optLong("created_at"),
    startedAt = o.optLongOrNull("started_at"), completedAt = o.optLongOrNull("completed_at"),
    currentRunStartedAt = o.optLongOrNull("current_run_started_at"),
    result = o.optStringOrNull("result"), latestSummary = o.optStringOrNull("latest_summary"),
    blockKind = o.optStringOrNull("block_kind"), consecutiveFailures = o.optInt("consecutive_failures"),
    lastFailureError = o.optStringOrNull("last_failure_error"), commentCount = o.optInt("comment_count"),
    parents = links?.optInt("parents") ?: 0, children = links?.optInt("children") ?: 0,
    progress = progress, warnings = o.optJSONObject("warnings")?.optInt("count") ?: 0,
  )
}

internal fun parseKanbanDetail(body: String): KanbanDetail {
  val o = JSONObject(body)
  val links = o.optJSONObject("links")
  val resolved = o.optJSONArray("link_tasks").objects().associate { it.optString("id") to KanbanLink(it.optString("id"), it.optString("title"), it.optString("status")) }
  fun linked(key: String): List<KanbanLink> = links?.optJSONArray(key)?.let { a ->
    (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.map { id -> resolved[id] ?: KanbanLink(id, id, "") }
  }.orEmpty()
  return KanbanDetail(
    task = parseKanbanTask(o.getJSONObject("task")),
    comments = o.optJSONArray("comments").objects().map {
      KanbanComment(it.optLong("id"), it.optString("author"), it.optString("body"), it.optLong("created_at"))
    },
    events = o.optJSONArray("events").objects().map {
      val p = it.optJSONObject("payload")
      KanbanEvent(
        id = it.optLong("id"), kind = it.optString("kind"), createdAt = it.optLong("created_at"), runId = it.optLongOrNull("run_id"),
        reason = p?.optStringOrNull("reason"), summary = p?.optStringOrNull("summary"), error = p?.optStringOrNull("error"),
        assignee = p?.optStringOrNull("assignee"), blockKind = p?.optStringOrNull("kind"),
      )
    },
    runs = o.optJSONArray("runs").objects().map {
      KanbanRun(
        it.optLong("id"), it.optStringOrNull("profile"), it.optString("status"), it.optStringOrNull("outcome"),
        it.optStringOrNull("summary"), it.optStringOrNull("error"), it.optLongOrNull("started_at"), it.optLongOrNull("ended_at"),
      )
    },
    parents = linked("parents"), children = linked("children"),
  )
}

internal fun parseKanbanWorkflow(body: String): KanbanWorkflow {
  val o = JSONObject(body)
  val manual = o.optJSONObject("manual")?.let { m ->
    m.keys().asSequence().associateWith { k -> m.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty() }
  }.orEmpty()
  val drag = o.optJSONArray("columns").objects().filter { it.optBoolean("drag_target", true) }.map { it.optString("key") }.toSet()
  return if (manual.isEmpty()) KanbanWorkflow.DEFAULT else KanbanWorkflow(manual, drag)
}

private fun JSONObject.optLongOrNull(key: String): Long? = if (!has(key) || isNull(key)) null else optLong(key).takeIf { it != 0L }
