package com.jeiel85.caduceus.ui.staff

import kotlin.math.sqrt

/**
 * How finely the staff is drawn, and whether it moves at all. Text and buttons are drawn by the same GPU, so a
 * staff that takes too much of it holds up the whole screen (with no GPU at all, long enough for Android to call
 * the app unresponsive). The first frames are timed to their end on the GPU, and the answer comes after a few of
 * them: as it is, smaller, or one still picture per gesture.
 */
internal class StaffPace {
  /** Drawn pixels per screen pixel, each way. */
  var scale = .72f; private set
  var still = tooSlow; private set
  private var looked = 0; private var awful = 0; private var best = Float.MAX_VALUE
  private var sum = 0f; private var counted = 0

  /** The next frame is to be waited for until the GPU is done with it. */
  val looking get() = !still && looked < LOOK

  /** One frame took [ms]. True when [scale] or [still] is another one now. */
  fun took(ms: Float): Boolean {
    if (still) return false
    if (looking) {
      looked++; best = minOf(best, ms); awful = if (ms > AWFUL_MS) awful + 1 else 0
      return if (awful == 2) stop() else if (looked == LOOK) judge(best) else false
    }
    // Later on only handing over and swapping are timed: they take long when the GPU falls behind (a hot phone).
    sum += ms; counted++
    if (counted < 90) return false
    val mean = sum / counted; sum = 0f; counted = 0
    return judge(mean)
  }

  private fun judge(ms: Float): Boolean {
    if (ms <= FINE_MS) return false
    val fits = scale * sqrt(GOAL_MS / ms)
    if (fits < LEAST && ms > BEARABLE_MS) return stop()
    if (scale <= LEAST) return false
    scale = maxOf(fits, LEAST); looked = 0; awful = 0; best = Float.MAX_VALUE
    return true
  }

  private fun stop(): Boolean { still = true; tooSlow = true; return true }

  companion object {
    private const val LOOK = 5; private const val LEAST = .36f
    private const val FINE_MS = 20f; private const val GOAL_MS = 14f; private const val BEARABLE_MS = 48f; private const val AWFUL_MS = 120f

    /** Found out once, known until the app is started again. */
    @Volatile var tooSlow = false
  }
}
