package com.jeiel85.caduceus.ui.chat

import com.jeiel85.caduceus.data.model.ReplyQuote

/** A message row the chat list can scroll to: its index in the list, who wrote it and the words it shows. */
data class JumpRow(val index: Int, val fromAgent: Boolean, val text: String)

/** Tapping a quote scrolls to the message it quotes, as in Telegram. */
object QuoteJump {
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
