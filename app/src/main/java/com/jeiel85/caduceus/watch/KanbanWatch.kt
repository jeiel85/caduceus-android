package com.jeiel85.caduceus.watch

import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask

/**
 * Which kanban cards to tell the user about (docs/DECISIONS.md D-022): the 15-minute check compares
 * the board with the one it saw last time, and the ntfy hook names a card that just finished or
 * blocked. Only what needs the user or what they asked for is told: a bot asks a question, a card
 * stops (blocked for another reason, e.g. repeated failures), a bot finishes a card. The user's own
 * cards (no bot) are never announced as done: the user finished them.
 */
object KanbanWatch {
  enum class Kind { ASKED, STOPPED, DONE }

  data class Alert(val task: KanbanTask, val kind: Kind)

  /** What a card's state says, or null when it is nothing to tell. */
  fun kindOf(t: KanbanTask): Kind? = when (t.status) {
    KanbanStatus.BLOCKED -> if (t.blockKind == "needs_input") Kind.ASKED else Kind.STOPPED
    KanbanStatus.DONE -> if (t.mine) null else Kind.DONE
    else -> null
  }

  /**
   * Cards that reached [Kind] since [previous] (a saved [encode]). The first pass ([previous] null)
   * only records the board: what was blocked or done before the phone looked is not news. A card new
   * since the last pass counts as having changed (created and finished within 15 minutes).
   */
  fun diff(previous: Map<String, String>?, tasks: List<KanbanTask>): Pair<Map<String, String>, List<Alert>> {
    val now = tasks.filter { it.status != KanbanStatus.ARCHIVED }.associate { it.id to state(it) }
    if (previous == null) return now to emptyList()
    val alerts = tasks.mapNotNull { t ->
      val kind = kindOf(t) ?: return@mapNotNull null
      if (previous[t.id] == state(t)) null else Alert(t, kind)
    }
    return now to alerts
  }

  /**
   * One card's state as compared between passes: the status, and while blocked the block's text, so
   * a card asking a second question after an answer is news again.
   */
  private fun state(t: KanbanTask): String =
    if (t.status == KanbanStatus.BLOCKED) "${t.status}:${(t.latestSummary ?: t.lastFailureError).orEmpty().take(80).hashCode()}" else t.status

  /**
   * The key [com.jeiel85.caduceus.push.RecentAlerts] marks so the same news from ntfy and from the
   * 15-minute check rings once: the card, what happened, and the start of what it says (a later
   * question or result on the same card is new).
   */
  fun alertKey(serverId: String, a: Alert): String =
    "kanban:$serverId/${a.task.id}/${a.kind.name}/" + text(a).orEmpty().trim().take(100).hashCode().toUInt().toString(16)

  /**
   * What the alert says under the card's title: the bot's question, why it stopped, or what it
   * produced. The board's summary is a 200-character preview and the detail's is whole, so keys use
   * only the first 100 characters.
   */
  fun text(a: Alert): String? = when (a.kind) {
    Kind.ASKED -> a.task.latestSummary
    Kind.STOPPED -> a.task.lastFailureError ?: a.task.latestSummary
    Kind.DONE -> a.task.output
  }?.trim()?.ifEmpty { null }

  fun encode(states: Map<String, String>): String = states.entries.joinToString("\n") { "${it.key}\t${it.value}" }

  fun decode(raw: String?): Map<String, String>? = raw?.lineSequence()?.mapNotNull { line ->
    val tab = line.indexOf('\t')
    if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1)
  }?.toMap()
}
