package com.jeiel85.caduceus.watch

/**
 * Alerts that reach Telegram without passing through Hermes (host timers: mail triage, repo
 * watchers, server monitor), read back from the log their sender keeps on the Hermes host
 * (docs/DECISIONS.md D-015). The folder holds one append-only file per day, `alerts-YYYY-MM-DD.log`,
 * each alert written as
 *
 * ```
 * === 2026-11-30 11:17:02 KST [mail]
 * <text, any number of lines>
 *
 * ```
 *
 * The `[profile]` tag says which bot sent it; an alert without one belongs to the default bot.
 */
object AlertLog {
  data class Entry(val stamp: String, val profile: String?, val text: String)

  /** How far the previous pass read: [count] alerts of the file [name]. */
  data class Mark(val name: String, val count: Int) {
    fun encode() = "$name|$count"

    companion object {
      fun decode(raw: String?): Mark? {
        val (n, c) = raw?.split('|', limit = 2)?.takeIf { it.size == 2 } ?: return null
        return c.toIntOrNull()?.let { Mark(n, it) }
      }
    }
  }

  private val FILE = Regex("""^alerts-\d{4}-\d{2}-\d{2}\.log$""")
  private val HEADER = Regex("""^=== (.+?)(?: \[([a-z0-9]+)])?\s*$""")

  fun isLogFile(name: String) = FILE.matches(name)

  fun parse(log: String): List<Entry> {
    val out = mutableListOf<Entry>()
    var head: MatchResult? = null
    val body = StringBuilder()
    fun flush() {
      val h = head ?: return
      out += Entry(h.groupValues[1].trim(), h.groupValues[2].ifEmpty { null }, body.toString().trim())
    }
    log.replace("\r\n", "\n").lineSequence().forEach { line ->
      val m = if (line.startsWith("=== ")) HEADER.matchEntire(line) else null
      if (m != null) {
        flush()
        head = m
        body.clear()
      } else if (head != null) {
        body.append(line).append('\n')
      }
    }
    flush()
    return out.filter { it.text.isNotEmpty() }
  }

  /**
   * [files] are the log's newest files, oldest first (name to its alerts). Returns where this pass
   * stopped and the alerts that are new since [mark]. With no [mark] (first pass for a server)
   * nothing is new: old alerts are not news.
   */
  fun diff(mark: Mark?, files: List<Pair<String, List<Entry>>>): Pair<Mark?, List<Entry>> {
    val last = files.lastOrNull() ?: return mark to emptyList()
    val next = Mark(last.first, last.second.size)
    if (mark == null) return next to emptyList()
    val fresh = files.flatMap { (name, entries) ->
      when {
        name < mark.name -> emptyList()
        // Fewer alerts than counted: the file was replaced; take nothing rather than repeat old ones.
        name == mark.name -> if (entries.size >= mark.count) entries.drop(mark.count) else emptyList()
        else -> entries
      }
    }
    return next to fresh
  }
}
