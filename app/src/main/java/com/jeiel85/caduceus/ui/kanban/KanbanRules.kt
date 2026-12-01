package com.jeiel85.caduceus.ui.kanban

import com.jeiel85.caduceus.data.model.KanbanDetail
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask

/**
 * The Tasks tab folds the server's eight columns into four groups a phone can show
 * (docs/DESIGN.md §3.9): what waits on the user first, then what bots are doing, what is queued,
 * and what is finished.
 */
enum class TaskGroup { NEEDS_YOU, ACTIVE, WAITING, DONE }

/** A labelled run of cards inside a group, in the order the group shows them. */
enum class TaskSection(val group: TaskGroup) {
  /** A bot asked a question (`blocked`, `needs_input`). */
  ASKED(TaskGroup.NEEDS_YOU),
  /** Blocked for another reason: repeated failures, a missing capability. */
  STOPPED(TaskGroup.NEEDS_YOU),
  /** The user's own cards: no bot assigned. */
  MINE(TaskGroup.NEEDS_YOU),
  RUNNING(TaskGroup.ACTIVE),
  REVIEW(TaskGroup.ACTIVE),
  /** Will be picked up at the next dispatcher tick. */
  READY(TaskGroup.WAITING),
  /** Waiting for parent cards to finish. */
  AFTER_PARENTS(TaskGroup.WAITING),
  /** Parked (`scheduled`): no bot takes it until it is started. */
  HELD(TaskGroup.WAITING),
  /** Triage: a raw idea the specifier or decomposer works on. */
  IDEA(TaskGroup.WAITING),
  DONE(TaskGroup.DONE),
}

object KanbanRules {
  /** Where a card goes; null for archived cards, which the tab does not show. */
  fun section(t: KanbanTask): TaskSection? = when {
    t.status == KanbanStatus.ARCHIVED -> null
    t.status == KanbanStatus.BLOCKED -> if (t.blockKind == "needs_input") TaskSection.ASKED else TaskSection.STOPPED
    t.status == KanbanStatus.DONE -> TaskSection.DONE
    t.status == KanbanStatus.RUNNING -> TaskSection.RUNNING
    t.status == KanbanStatus.REVIEW -> TaskSection.REVIEW
    t.mine -> TaskSection.MINE
    t.status == KanbanStatus.READY -> TaskSection.READY
    t.status == KanbanStatus.TODO -> TaskSection.AFTER_PARENTS
    t.status == KanbanStatus.SCHEDULED -> TaskSection.HELD
    t.status == KanbanStatus.TRIAGE -> TaskSection.IDEA
    else -> TaskSection.READY
  }

  /** The non-empty sections of [group], each keeping the server's order (dispatch order; done newest first). */
  fun sections(tasks: List<KanbanTask>, group: TaskGroup): List<Pair<TaskSection, List<KanbanTask>>> {
    val bySection = tasks.groupBy { section(it) }
    return TaskSection.entries.filter { it.group == group }.mapNotNull { s -> bySection[s]?.takeIf { it.isNotEmpty() }?.let { s to it } }
  }

  fun count(tasks: List<KanbanTask>, group: TaskGroup): Int = tasks.count { section(it)?.group == group }

  /** Cards that wait on the user: the badge on the tab and the card on Home. */
  fun needsYou(tasks: List<KanbanTask>): Int = count(tasks, TaskGroup.NEEDS_YOU)

  /** The board view's columns: the server's order, archived left out. */
  fun columns(tasks: List<KanbanTask>): List<Pair<String, List<KanbanTask>>> =
    KanbanStatus.ORDER.map { s -> s to tasks.filter { it.status == s } }

  /**
   * A card's history as the detail screen shows it: comments and the events a person cares about,
   * oldest first. Claim, spawn, heartbeat and worker bookkeeping (most of the rows) are left out,
   * and so is `commented`, whose comment is already listed.
   */
  fun timeline(d: KanbanDetail): List<TimelineItem> {
    val events = d.events.mapNotNull { e ->
      val kind = when (e.kind) {
        "created" -> NoteKind.CREATED
        "claimed" -> NoteKind.STARTED
        "blocked" -> if (d.task.blockKindFor(e) == "needs_input") return@mapNotNull TimelineItem.Asked(e.createdAt, e.id, e.reason.orEmpty()) else NoteKind.BLOCKED
        "unblocked" -> NoteKind.RESUMED
        "promoted" -> NoteKind.READY
        "dependency_wait" -> NoteKind.WAITING_PARENTS
        "assigned" -> NoteKind.ASSIGNED
        "scheduled" -> NoteKind.HELD
        "completed" -> NoteKind.COMPLETED
        "review_requested", "review" -> NoteKind.REVIEW
        "gave_up", "crashed", "timed_out", "spawn_failed" -> NoteKind.FAILED
        "reclaimed" -> NoteKind.RECLAIMED
        "archived" -> NoteKind.ARCHIVED
        else -> return@mapNotNull null
      }
      TimelineItem.Note(e.createdAt, e.id, kind, detail = e.reason ?: e.summary ?: e.error ?: e.assignee)
    }
    val comments = d.comments.map { TimelineItem.Comment(it.createdAt, it.id, it.author, it.body) }
    // Same second: the comment first, so an answer reads before the "resumed" it caused.
    return (events + comments).sortedWith(compareBy<TimelineItem>({ it.at }, { if (it is TimelineItem.Comment) 0 else 1 }, { it.order }))
  }

  /** Every `blocked` event carries its kind in the payload on newer servers; older ones only on the task. */
  private fun KanbanTask.blockKindFor(e: com.jeiel85.caduceus.data.model.KanbanEvent): String? =
    e.blockKind ?: blockKind

  /** How long a running card has been at it, in whole minutes. */
  fun runningMinutes(t: KanbanTask, nowSec: Long): Long? =
    (t.currentRunStartedAt ?: t.startedAt)?.takeIf { t.status == KanbanStatus.RUNNING }?.let { ((nowSec - it) / 60).coerceAtLeast(0) }
}

enum class NoteKind { CREATED, STARTED, BLOCKED, RESUMED, READY, WAITING_PARENTS, ASSIGNED, HELD, COMPLETED, REVIEW, FAILED, RECLAIMED, ARCHIVED }

sealed interface TimelineItem {
  val at: Long
  val order: Long

  data class Note(override val at: Long, override val order: Long, val kind: NoteKind, val detail: String?) : TimelineItem
  /** A bot's question that blocked the card. */
  data class Asked(override val at: Long, override val order: Long, val question: String) : TimelineItem
  data class Comment(override val at: Long, override val order: Long, val author: String, val body: String) : TimelineItem
}
