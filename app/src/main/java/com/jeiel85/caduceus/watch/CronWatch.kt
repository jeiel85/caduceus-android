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

  fun encode(baseline: Map<String, String>): String = JSONObject(baseline).toString()

  fun decode(raw: String?): Map<String, String>? = raw?.let {
    runCatching { JSONObject(it).let { o -> o.keys().asSequence().associateWith { k -> o.optString(k) } } }.getOrNull()
  }
}
