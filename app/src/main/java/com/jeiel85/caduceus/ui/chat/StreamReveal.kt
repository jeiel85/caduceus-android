package com.jeiel85.caduceus.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * Paces a streaming reply's text so it flows in a few characters per frame instead of jumping a whole server chunk
 * at a time. Each chunk sets an even speed that spreads what is not yet shown over the usual gap between chunks,
 * so the text keeps moving until the next one lands; after the turn ends the rest drains quickly.
 *
 * Pure and clock-free (times are passed in) so it can be tested off-device.
 */
internal class RevealPacer(initiallyShown: Int) {
  private var shown = initiallyShown.toFloat()
  private var target = initiallyShown
  private var lastFrameNs = 0L
  private var lastArrivalNs = 0L
  private var gapSec = FIRST_GAP_SEC
  private var speedCps = MIN_CPS

  /** Characters revealed so far. */
  val revealed: Int get() = shown.toInt()

  /** One frame at [nowNs] with the reply now [length] characters long; returns the characters to show. */
  fun step(length: Int, nowNs: Long, streaming: Boolean): Int {
    val dtSec = if (lastFrameNs == 0L) 0f else ((nowNs - lastFrameNs).coerceAtLeast(0L) / 1e9f).coerceAtMost(MAX_FRAME_SEC)
    lastFrameNs = nowNs
    if (shown > length) shown = length.toFloat()
    if (length > target) {
      if (lastArrivalNs != 0L) {
        val gap = ((nowNs - lastArrivalNs) / 1e9f).coerceIn(MIN_GAP_SEC, MAX_GAP_SEC)
        gapSec += GAP_SMOOTHING * (gap - gapSec)
      }
      lastArrivalNs = nowNs
      speedCps = ((length - shown) / (gapSec * GAP_SLACK)).coerceIn(MIN_CPS, MAX_CPS)
    }
    target = length
    val backlog = length - shown
    if (backlog > 0f) {
      val cps = if (streaming) speedCps else maxOf(speedCps, backlog / FINISH_SEC)
      shown = (shown + cps * dtSec).coerceAtMost(length.toFloat())
    }
    return revealed
  }

  companion object {
    /** Slowest pace, so a lone small chunk still types out rather than crawling. */
    const val MIN_CPS = 40f
    const val MAX_CPS = 6000f
    /** Before two chunks have arrived there is no gap to go by. */
    const val FIRST_GAP_SEC = 0.15f
    /** A long pause (a tool running) doesn't make the next chunk crawl out over seconds. */
    const val MAX_GAP_SEC = 0.8f
    /** After the turn ends, whatever is left drains this fast. */
    const val FINISH_SEC = 0.15f
    /** Spread a chunk a little past the expected gap, so a slightly late next chunk doesn't leave a stall. */
    private const val GAP_SLACK = 1.15f
    private const val GAP_SMOOTHING = 0.3f
    private const val MIN_GAP_SEC = 1f / 60f
    /** A stalled frame (app in background, jank) doesn't dump the whole backlog at once. */
    private const val MAX_FRAME_SEC = 0.1f
  }
}

/** The first [count] characters of [text], never ending between the two halves of a surrogate pair (emoji). */
internal fun revealPrefix(text: String, count: Int): String {
  var end = count.coerceIn(0, text.length)
  if (end in 1 until text.length && text[end - 1].isHighSurrogate()) end++
  return text.substring(0, end)
}

/**
 * The part of [text] to show now. Text already present on first composition shows at once (finished replies,
 * history, a row scrolled back into view); what arrives later is paced by [RevealPacer]. The second value is
 * true while text is still being revealed.
 */
@Composable
internal fun rememberRevealedText(text: String, streaming: Boolean): Pair<String, Boolean> {
  val pacer = remember { RevealPacer(text.length) }
  var shown by remember { mutableIntStateOf(text.length) }
  LaunchedEffect(text, streaming) {
    while (true) {
      val caughtUp = withFrameNanos { now ->
        shown = pacer.step(text.length, now, streaming)
        shown >= text.length
      }
      if (caughtUp) break
    }
  }
  val visible = revealPrefix(text, shown)
  return visible to (visible.length < text.length)
}
