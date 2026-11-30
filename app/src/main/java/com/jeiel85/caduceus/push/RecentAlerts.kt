package com.jeiel85.caduceus.push

import android.content.SharedPreferences

/**
 * A cron run can reach the phone twice: pushed through ntfy at once, and found again by the
 * 15-minute check. Whichever comes first marks the job; the other skips it within [WINDOW_MS].
 */
class RecentAlerts(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
  /** True if [jobId] was not alerted recently; then it is marked as alerted now. */
  @Synchronized fun claim(jobId: String): Boolean {
    val t = now()
    val last = prefs.getLong(KEY + jobId, 0L)
    if (last != 0L && t - last in 0 until WINDOW_MS) return false
    val key = KEY + jobId
    val edit = prefs.edit()
    // Old marks are dropped as new ones are written, so the file stays small. The key being marked now
    // is left out: in one Editor a later remove() of the same key would win over its putLong().
    prefs.all.forEach { (k, v) -> if (k != key && k.startsWith(KEY) && v is Long && t - v >= WINDOW_MS) edit.remove(k) }
    edit.putLong(key, t).apply()
    return true
  }

  companion object {
    const val WINDOW_MS = 30 * 60 * 1000L

    /** A host alert's key: the same text from ntfy and from the alert log is one alert. */
    fun alertKey(text: String): String = "alert:" + text.trim().take(500).hashCode().toUInt().toString(16)
    private const val KEY = "job."
  }
}
