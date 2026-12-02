package com.jeiel85.caduceus.ui.chat

import com.jeiel85.caduceus.data.model.ReplyQuote

/**
 * A message row the chat list can scroll to: its index in the list, who wrote it and the words it shows.
 * [id] names the row whatever is loaded around it later (its block and place in it, or the live message's key).
 */
data class JumpRow(val index: Int, val fromAgent: Boolean, val text: String, val id: String = "")

/** Tapping a quote scrolls to the message it quotes, as in Telegram. */
object QuoteJump {
  /** Older pages read for one tapped quote before giving up: the quoted message may be in another chat altogether. */
  const val MAX_PAGES = 5

  enum class Step { JUMP, LOAD, GIVE_UP }

  /** What a tapped quote does next: scroll to its message, read one more older page, or say it is not here. */
  fun step(found: Boolean, hasOlder: Boolean, pagesRead: Int): Step = when {
    found -> Step.JUMP
    hasOlder && pagesRead < MAX_PAGES -> Step.LOAD
    else -> Step.GIVE_UP
  }

  /**
   * The latest row above [before] whose words are [q]'s, or null when that message is not loaded (an older session,
   * or another chat such as Telegram). A quote read back from the history can come out cut short (docs/DECISIONS.md
   * D-019 limits), so a row that starts with the quoted words counts when no row matches whole.
   */
  fun find(rows: List<JumpRow>, q: ReplyQuote, before: Int): Int? {
    val want = q.text.trim()
    if (want.isEmpty()) return null
    val above = rows.filter { it.index < before && it.fromAgent == q.fromAgent }
    return (above.lastOrNull { it.text.trim() == want } ?: above.lastOrNull { it.text.trimStart().startsWith(want) })?.index
  }
}
