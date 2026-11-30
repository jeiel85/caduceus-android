package com.jeiel85.caduceus

import com.jeiel85.caduceus.ui.chat.RevealPacer
import com.jeiel85.caduceus.ui.chat.revealPrefix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamRevealTest {
  private val frameNs = 16_666_667L

  /** Runs frames from [fromNs] for [frames] frames with the reply at [length]; returns the time after the last one. */
  private fun RevealPacer.frames(length: Int, fromNs: Long, frames: Int, streaming: Boolean = true, seen: MutableList<Int>? = null): Long {
    var t = fromNs
    repeat(frames) { val n = step(length, t, streaming); seen?.add(n); t += frameNs }
    return t
  }

  @Test fun textPresentAtStartShowsAtOnce() {
    val p = RevealPacer(120)
    assertEquals(120, p.step(120, 1_000L, streaming = false))
  }

  @Test fun aBurstIsSpreadOverFramesNotShownInOneJump() {
    val p = RevealPacer(0)
    val seen = mutableListOf<Int>()
    p.frames(length = 80, fromNs = 1_000_000_000L, frames = 6, seen = seen)
    assertTrue("first frames show only part of the chunk: $seen", seen.last() in 1 until 80)
    // Each frame adds a few characters, never the whole chunk.
    seen.zipWithNext().forEach { (a, b) -> assertTrue("step $a -> $b", b - a in 0..30) }
  }

  @Test fun burstyChunksFlowAtAnEvenPaceWithoutLongStalls() {
    // 80 characters every 600 ms, like a gateway that batches tokens.
    val p = RevealPacer(0)
    val seen = mutableListOf<Int>()
    var t = 1_000_000_000L
    var length = 0
    repeat(8) {
      length += 80
      t = p.frames(length, t, frames = 36, seen = seen) // 36 frames ≈ 600 ms
    }
    // After the pace settles (last 4 chunks), no run of more than ~6 frames (100 ms) without progress.
    val settled = seen.drop(36 * 4)
    var still = 0; var longest = 0
    settled.zipWithNext().forEach { (a, b) -> if (b == a) { still++; longest = maxOf(longest, still) } else still = 0 }
    assertTrue("longest stall $longest frames", longest <= 6)
    // And it keeps up: never more than one chunk and a bit behind.
    assertTrue("lag ${length - seen.last()}", length - seen.last() <= 100)
  }

  @Test fun fastSmoothStreamKeepsUp() {
    // 12 characters every 30 ms (fake-hermes).
    val p = RevealPacer(0)
    var t = 1_000_000_000L
    var length = 0
    var shown = 0
    repeat(60) {
      length += 12
      shown = p.step(length, t, true); t += 15_000_000L
      shown = p.step(length, t, true); t += 15_000_000L
    }
    assertTrue("lag ${length - shown}", length - shown <= 24)
  }

  @Test fun afterTheTurnEndsTheRestDrainsQuickly() {
    val p = RevealPacer(0)
    var t = p.frames(length = 40, fromNs = 1_000_000_000L, frames = 2)
    // A large final text lands at once with the turn complete.
    t = p.frames(length = 2_000, fromNs = t, frames = 30, streaming = false) // 0.5 s
    assertEquals(2_000, p.step(2_000, t, streaming = false))
  }

  @Test fun shorterFinalTextNeverShowsMoreThanItHas() {
    val p = RevealPacer(0)
    val t = p.frames(length = 300, fromNs = 1_000_000_000L, frames = 60)
    assertEquals(100, p.step(100, t, streaming = false))
  }

  @Test fun aStalledFrameDoesNotDumpTheBacklog() {
    val p = RevealPacer(0)
    p.step(1_000, 1_000_000_000L, true)
    // Five seconds pass in one frame (app was in the background).
    val shown = p.step(1_000, 6_000_000_000L, true)
    assertTrue("shown $shown", shown < 1_000)
  }

  @Test fun prefixNeverSplitsAnEmoji() {
    val text = "ok 😀 done"
    assertEquals("ok 😀", revealPrefix(text, 4))
    assertEquals("ok ", revealPrefix(text, 3))
    assertEquals(text, revealPrefix(text, 999))
    assertEquals("", revealPrefix(text, -1))
  }
}
