package com.jeiel85.caduceus.data.model

/**
 * Hermes kanban (dashboard plugin `kanban`, `/api/plugins/kanban/`): a board of tasks that bots
 * (profiles) pick up and work on. Column keys are the server's `tasks.status` values
 * (hermes_cli/kanban_workflow.py DEFAULT_WORKFLOW); see docs/DECISIONS.md D-020.
 */
object KanbanStatus {
  const val TRIAGE = "triage"
  const val TODO = "todo"
  const val SCHEDULED = "scheduled"
  const val READY = "ready"
  const val RUNNING = "running"
  const val BLOCKED = "blocked"
  const val REVIEW = "review"
  const val DONE = "done"
  const val ARCHIVED = "archived"

  /** Board order. */
  val ORDER = listOf(TRIAGE, TODO, SCHEDULED, READY, RUNNING, BLOCKED, REVIEW, DONE)
}

/** One card as `GET /board` lists it (the summary there is a 200-character preview). */
data class KanbanTask(
  val id: String,
  val title: String,
  val body: String = "",
  /** Profile that works on it; null for a card nobody is assigned to (the app's "only me"). */
  val assignee: String? = null,
  val status: String,
  val priority: Int = 0,
  val createdBy: String = "",
  val createdAt: Long = 0,
  val startedAt: Long? = null,
  val completedAt: Long? = null,
  /** Start of the current run (a retry restarts the clock); null when nothing runs. */
  val currentRunStartedAt: Long? = null,
  val result: String? = null,
  /** The latest run's hand-off summary. Some bots put their whole answer here and leave [result] empty. */
  val latestSummary: String? = null,
  /** Why it is blocked (`needs_input`, `dependency`, `capability`, `transient`); kept after an unblock, so read it only while blocked. */
  val blockKind: String? = null,
  val consecutiveFailures: Int = 0,
  val lastFailureError: String? = null,
  val commentCount: Int = 0,
  val parents: Int = 0,
  val children: Int = 0,
  /** Children done / total; null without children. */
  val progress: Pair<Int, Int>? = null,
  /** Active diagnostics (stuck, crashed, …); 0 when the card is healthy. */
  val warnings: Int = 0,
) {
  /** What the work produced: the result, else the run's summary (verified on hermes-a1, 2026-12-01). */
  val output: String? get() = result?.takeIf { it.isNotBlank() } ?: latestSummary?.takeIf { it.isNotBlank() }
  val mine: Boolean get() = assignee.isNullOrBlank()
}

data class KanbanBoard(
  val tasks: List<KanbanTask>,
  /** Profiles that can take a card. */
  val assignees: List<String>,
  /** Highest event id, the cursor for `/events`. */
  val latestEventId: Long,
)

data class KanbanComment(val id: Long, val author: String, val body: String, val createdAt: Long)

/** A `task_events` row; only the payload fields the app shows are kept. */
data class KanbanEvent(
  val id: Long,
  val kind: String,
  val createdAt: Long,
  val runId: Long? = null,
  /** `blocked`/`scheduled` reason (a bot's question for `needs_input`). */
  val reason: String? = null,
  /** `completed` hand-off summary. */
  val summary: String? = null,
  /** `gave_up`/`crashed`/`timed_out` error. */
  val error: String? = null,
  /** `assigned`/`created` assignee. */
  val assignee: String? = null,
  /** `blocked` kind (`needs_input`, …). */
  val blockKind: String? = null,
)

data class KanbanRun(
  val id: Long,
  val profile: String?,
  val status: String,
  val outcome: String?,
  val summary: String?,
  val error: String?,
  val startedAt: Long?,
  val endedAt: Long?,
)

data class KanbanLink(val id: String, val title: String, val status: String)

/** `GET /tasks/{id}`: the full card and what belongs to it. */
data class KanbanDetail(
  val task: KanbanTask,
  val comments: List<KanbanComment>,
  val events: List<KanbanEvent>,
  val runs: List<KanbanRun>,
  val parents: List<KanbanLink>,
  val children: List<KanbanLink>,
)

/**
 * `GET /workflow`: which moves a person may request (`manual`, source → targets) and which columns
 * take a card by hand (`drag_target`). Running is never a target: only the dispatcher sets it.
 */
data class KanbanWorkflow(val manual: Map<String, Set<String>>, val dragTargets: Set<String>) {
  /**
   * `scheduled` is no drag target (the web board asks for a wake time there), but `PATCH status`
   * accepts it without one (`schedule_task`), and the app parks held cards there (D-020).
   */
  fun canMove(from: String, to: String): Boolean =
    from != to && to != KanbanStatus.RUNNING && to in dragTargets.plus(KanbanStatus.SCHEDULED) && to in manual[from].orEmpty()

  companion object {
    /** v0.23.4's table, used until the server's arrives (and on a server without the route). */
    val DEFAULT = KanbanWorkflow(
      manual = mapOf(
        "triage" to setOf("todo", "ready"),
        "todo" to setOf("triage", "scheduled", "ready"),
        "scheduled" to setOf("triage", "todo", "ready"),
        "ready" to setOf("triage", "todo", "scheduled", "blocked", "review", "done"),
        "running" to setOf("triage", "todo", "scheduled", "ready", "blocked", "review", "done"),
        "blocked" to setOf("triage", "todo", "scheduled", "ready", "done"),
        "review" to setOf("triage", "todo", "ready", "done"),
        "done" to setOf("triage", "todo", "ready"),
        "archived" to setOf("triage", "todo", "ready"),
      ),
      dragTargets = setOf("triage", "todo", "ready", "blocked", "done"),
    )
  }
}
