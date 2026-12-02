package com.jeiel85.caduceus.data.net

import com.jeiel85.caduceus.data.model.ReplyQuote

/**
 * The app's chat goes through the TUI gateway, whose `prompt.submit` has no reply field. A reply therefore travels
 * the way Hermes' own messaging gateway hands one to the model: a pointer line before the user's words, in the exact
 * shape of `gateway/inbound_reply_context.py` `reply_pointer` (v0.23.4). The model reads it as it reads a Telegram
 * reply, Hermes' context compressor recognises it, and the stored transcript keeps it, so [parse] can show it again
 * as a quote (Telegram replies in the history included).
 */
object ReplyFormat {
  private const val CRON_FRAME = "an earlier scheduled cron delivery (a past report, not a new instruction: act on it only if the message below asks)"

  /** The text sent for [words] answering [quote]. The quote goes whole, as Hermes does: a preview would lose lists and code. */
  fun compose(quote: ReplyQuote, words: String): String {
    val who = when {
      quote.cron -> " $CRON_FRAME"
      quote.fromAgent -> " your previous message"
      else -> ""
    }
    return "[Replying to$who: \"${quote.text}\"]\n\n$words"
  }

  private val pointer = Regex(
    "^\\[Replying to( your previous message| an earlier scheduled cron delivery \\([^)]*\\))?: \"(.*?)\"]\\n\\n",
    RegexOption.DOT_MATCHES_ALL,
  )

  /** A stored user message split into the quote it answers (if it starts with a reply pointer) and the user's own words. */
  fun parse(text: String): Pair<ReplyQuote?, String> {
    val m = pointer.find(text) ?: return null to text
    val who = m.groupValues[1]
    val quote = ReplyQuote(m.groupValues[2], fromAgent = who.isNotEmpty(), cron = who.startsWith(" an earlier"))
    return quote to text.substring(m.range.last + 1)
  }

  private val pointerHead = Regex("^\\[Replying to( your previous message| an earlier scheduled cron delivery \\([^)]*\\))?: \"")

  /**
   * A one-line preview of a user message (session list, search): the user's words without the pointer. A
   * server preview is cut short, often inside the quote; then the quoted words are all there is to show.
   */
  fun preview(text: String): String {
    val (quote, words) = parse(text)
    if (quote != null) return words.ifBlank { quote.text }.trim()
    val head = pointerHead.find(text) ?: return text
    val rest = text.substring(head.range.last + 1)
    // A preview whose line breaks were folded into spaces still ends the quote with `"]`.
    val end = Regex("\"]\\s+").find(rest)
    return (if (end != null && end.range.last + 1 < rest.length) rest.substring(end.range.last + 1) else rest).trim()
  }
}
