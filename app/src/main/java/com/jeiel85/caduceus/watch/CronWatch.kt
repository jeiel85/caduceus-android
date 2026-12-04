package com.jeiel85.caduceus.watch

import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.CronJob
import org.json.JSONObject

/**
 * Which cron jobs finished a run since the last background check (docs/DECISIONS.md D-013).
 *
 * The baseline maps `profile/jobId` to the job's `last_run_at` ("" = never ran). Hermes stamps
 * `last_run_at` when a run completes, so a changed value is a finished run.
 */
object CronWatch {
  data class Outcome(val baseline: Map<String, String>, val finished: List<CronJob>)

  fun key(job: CronJob) = job.profile + "/" + job.id

  /**
   * [baseline] null = first check for this server: record what is there, notify nothing (old runs
   * are not news). A job missing from the baseline (created since) is recorded the same way.
   */
  fun diff(baseline: Map<String, String>?, jobs: List<CronJob>): Outcome {
    val next = jobs.associate { key(it) to it.lastRunAt.orEmpty() }
    if (baseline == null) return Outcome(next, emptyList())
    val finished = jobs.filter { j ->
      val before = baseline[key(j)] ?: return@filter false
      !j.lastRunAt.isNullOrEmpty() && j.lastRunAt != before
    }
    return Outcome(next, finished)
  }

  /** The notification's wording for Hermes' `last_status`. */
  fun statusText(status: String?): Int = when (status) {
    "error" -> R.string.watch_cron_failed
    "delivery_failed" -> R.string.watch_cron_delivery_failed
    "cancelled" -> R.string.watch_cron_cancelled
    else -> R.string.watch_cron_done
  }

  /**
   * Hermes' scheduling prompt, the first user message of a cron session that ran: `[IMPORTANT: You are
   * running as a scheduled cron job. …]`. A run that ended silently stores nothing, so a session the
   * user later wrote into may start with the user's own words instead (D-029).
   */
  fun isCronPrompt(text: String): Boolean = text.trimStart().let { it.startsWith("[IMPORTANT:") && it.contains("cron", ignoreCase = true) }

  /**
   * The run chose to say nothing, so Hermes delivered nothing (Telegram stays quiet too): a
   * `[SILENT]` / `SILENT` / `NO_REPLY` answer, as the whole reply or its own first or last line, or
   * a reply opening with `[SILENT]`. Mirrors gateway/response_filters.is_autonomous_silence_response
   * in Hermes v0.23.4 without its damaged-marker tolerance; a marker mid-sentence is real content.
   */
  fun isSilence(reply: String): Boolean {
    val text = reply.trim()
    if (text.isEmpty()) return false
    val lines = text.lines().filter { it.isNotBlank() }
    if (bare(text).startsWith("[silent]")) return true
    return listOf(text, lines.first(), lines.last()).any { bare(it) in SILENCE }
  }

  /** A run's output doc says Hermes recorded it as silent (no output, wakeAgent=false, an unchanged monitor). */
  fun isSilentDoc(preview: String) = SILENT_DOC.containsMatchIn(preview)

  /**
   * What an output doc's preview says past its `# Cron Job / Job ID / Run Time / Mode` header: the
   * script's output, or the agent's answer. Null when nothing is left (the doc was only the header).
   */
  fun docText(preview: String): String? {
    val body = when {
      DOC_RULE in preview -> preview.substringAfter(DOC_RULE)
      "## Response" in preview -> preview.substringAfterLast("## Response")
      preview.trimStart().startsWith("# Cron Job:") -> DOC_HEADER.replace(preview, "")
      else -> preview
    }
    return body.trim().replaceFirst(STATUS_LABEL, "").ifEmpty { null }
  }

  private fun bare(s: String): String {
    var t = s.trim()
    while (t.length >= 2 && t.first() in WRAP && t.last() == t.first()) t = t.substring(1, t.length - 1).trim()
    return t.trimEnd('.', '!', '。').trim().lowercase()
  }

  private val SILENCE = setOf("[silent]", "silent", "no_reply", "no reply", "[no_reply]", "[no reply]")
  private val WRAP = setOf('`', '*', '_')
  private val SILENT_DOC = Regex("""\*\*Status:\*\*\s*(silent|no_change)\b""")
  /** Header lines of a doc as the runs list collapses them onto one line. */
  private val DOC_HEADER = Regex("""^\s*# Cron Job:.*?\*\*Mode:\*\*\s*\S+(\s*\([^)]*\))?\s*""")
  private const val DOC_RULE = " --- "
  /** The doc's own English label; the alert's status line already says how the run went. */
  private val STATUS_LABEL = Regex("""^\*\*Status:\*\*\s*""")

  fun encode(baseline: Map<String, String>): String = JSONObject(baseline).toString()

  fun decode(raw: String?): Map<String, String>? = raw?.let {
    runCatching { JSONObject(it).let { o -> o.keys().asSequence().associateWith { k -> o.optString(k) } } }.getOrNull()
  }
}
