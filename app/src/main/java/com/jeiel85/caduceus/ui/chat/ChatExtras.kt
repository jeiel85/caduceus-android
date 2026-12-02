package com.jeiel85.caduceus.ui.chat

import androidx.annotation.StringRes
import com.jeiel85.caduceus.R

/*
 * What a Hermes chat has in Telegram beyond words (docs/DECISIONS.md D-025): commands typed with a
 * slash, files the user sends, and pictures or files the bot sends back.
 */

/** A file ready to send (`file.attach`, tui_gateway/methods_prompt.py): its bytes go as a data URL. */
class PreparedFile(val name: String, val mime: String, val bytes: ByteArray)

object FilePrep {
  const val MAX_FILES = 4
  /** Per file. Hermes takes far more, but the bytes travel base64-encoded in one socket frame held in memory. */
  const val MAX_BYTES = 20 * 1024 * 1024

  /** Where the words end and Hermes' file references begin in a stored message. */
  fun withRefs(prompt: String, refs: List<String>): String = if (refs.isEmpty()) prompt else prompt + "\n\n" + refs.joinToString("\n")

  /**
   * The reverse of [withRefs] for a message read back from history: the user's words, and the names of the
   * files it ended with. Only a closing block made of nothing but `@file:` lines counts.
   */
  fun splitRefs(text: String): Pair<String, List<String>> {
    val lines = text.trimEnd().split('\n')
    val start = lines.indexOfLast { !it.startsWith(REF) || it.length == REF.length } + 1
    if (start == lines.size || (start > 0 && lines[start - 1].isNotBlank())) return text to emptyList()
    val names = lines.drop(start).map { it.removePrefix(REF).trim().trim('"', '\'', '`').trimEnd('/').substringAfterLast('/').substringAfterLast('\\') }
    if (names.any { it.isEmpty() }) return text to emptyList()
    return lines.take(start).joinToString("\n").trimEnd() to names
  }

  private const val REF = "@file:"
}

/** A slash command the app offers; the server knows more, and anything typed after a slash is sent to it. */
data class SlashCommand(val name: String, @StringRes val about: Int, val takesArgument: Boolean = false, val local: Boolean = false)

object SlashCommands {
  /** Commands the phone answers itself: they are about the app's own screen, not the session. */
  const val NEW = "new"
  const val STOP = "stop"

  val all = listOf(
    SlashCommand(NEW, R.string.slash_new, local = true),
    SlashCommand(STOP, R.string.slash_stop, local = true),
    SlashCommand("retry", R.string.slash_retry),
    SlashCommand("undo", R.string.slash_undo),
    SlashCommand("model", R.string.slash_model, takesArgument = true),
    SlashCommand("compress", R.string.slash_compress),
    SlashCommand("usage", R.string.slash_usage),
    SlashCommand("status", R.string.slash_status),
    SlashCommand("help", R.string.slash_help),
  )

  /** The command name when [text] is one ("/model gpt" → "model"); null for ordinary words, a path, or "/ ". */
  fun name(text: String): String? {
    val t = text.trim()
    if (!t.startsWith("/") || t.length < 2) return null
    val word = t.substring(1).takeWhile { !it.isWhitespace() }
    // "/home/me/notes.txt" is a path somebody pasted, not a command.
    return word.lowercase().takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' || c == ':' } }
  }

  fun argument(text: String): String = text.trim().substringAfter(' ', "").trim()

  /** What to offer while the name is still being typed; nothing once it has an argument or is complete and unique. */
  fun suggest(draft: String): List<SlashCommand> {
    if (!draft.startsWith("/") || draft.any { it.isWhitespace() }) return emptyList()
    val typed = draft.substring(1).lowercase()
    return all.filter { it.name.startsWith(typed) }
  }
}

/** Something the bot's message points at: a picture or file on the server, or a picture on the web. */
data class MediaRef(val source: String, val label: String) {
  val remote: Boolean get() = source.startsWith("http://") || source.startsWith("https://")
  val image: Boolean get() = source.substringBefore('?').substringAfterLast('.', "").lowercase() in IMAGE_TYPES
  val name: String get() = source.substringBefore('?').trimEnd('/').substringAfterLast('/').substringAfterLast('\\').ifEmpty { source }

  private companion object {
    val IMAGE_TYPES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
  }
}

object MediaRefs {
  /** Hermes' marker for a file to deliver: `MEDIA:/path/to/file` (gateway/platforms/base.py extracts it for Telegram). */
  private val marker = Regex("""MEDIA:\s*(?:"([^"\n]+)"|'([^'\n]+)'|`([^`\n]+)`|(\S+))""")
  private val mdImage = Regex("""!\[([^\]\n]*)]\(([^)\s]+)\)""")

  /**
   * [text] without its media markers and markdown images, and what they pointed at, in order.
   * Code blocks are left alone: a marker inside one is something being shown, not sent.
   */
  fun split(text: String): Pair<String, List<MediaRef>> {
    if ("MEDIA:" !in text && "![" !in text) return text to emptyList()
    val refs = mutableListOf<MediaRef>()
    val out = StringBuilder()
    var fenced = false
    for (line in text.split('\n')) {
      if (line.trimStart().startsWith("```")) fenced = !fenced
      if (fenced) { out.append(line).append('\n'); continue }
      var rest = mdImage.replace(line) { m -> refs += MediaRef(m.groupValues[2], m.groupValues[1]); "" }
      rest = marker.replace(rest) { m ->
        val path = m.groupValues.drop(1).first { it.isNotEmpty() }.trimEnd('.', ',', ')')
        refs += MediaRef(path, "")
        ""
      }
      // A line that held only a marker leaves no empty line behind.
      if (rest.isBlank() && line.isNotBlank()) continue
      out.append(rest.trimEnd()).append('\n')
    }
    return out.toString().trim('\n') to refs.distinct()
  }
}

/** A message handed to another app through the share sheet. */
object ChatShare {
  /**
   * The intent crosses Binder, whose transaction buffer is about 1 MB for the whole process; a full cron
   * result of several hundred KB (two bytes a char) would throw `TransactionTooLargeException` from
   * `startActivity`. Longer text is cut here, never inside a surrogate pair, and says it was cut.
   */
  const val MAX_CHARS = 100_000

  fun capped(text: String): String {
    if (text.length <= MAX_CHARS) return text
    var end = MAX_CHARS
    if (Character.isHighSurrogate(text[end - 1])) end--
    return text.substring(0, end) + "\n…"
  }
}
