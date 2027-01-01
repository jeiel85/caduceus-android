package com.jeiel85.caduceus.staff

import com.jeiel85.caduceus.ui.staff.StaffPace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The staff gives way to text and buttons: how much of the GPU it may take is settled within its first frames. */
class StaffPaceTest {
  @After fun forget() { StaffPace.tooSlow = false }

  /** Frames on a GPU that needs [full] ms for the staff at its first size, until nothing changes any more. */
  private fun on(full: Float, fixed: Float = 0f): Pair<StaffPace, Int> {
    val p = StaffPace(); var frames = 0
    while (p.looking) { p.took(fixed + full * (p.scale / .72f).let { it * it }); frames++ }
    return p to frames
  }

  @Test fun aFastPhoneDrawsItInFull() { val (p, n) = on(6f); assertEquals(.72f, p.scale, 0f); assertFalse(p.still); assertEquals(5, n) }

  @Test fun aSlowerOneDrawsItSmaller() {
    val (p, _) = on(40f)
    assertFalse(p.still); assertTrue("${p.scale}", p.scale in .36f.. .5f)
    val (q, _) = on(40f, fixed = 6f)
    assertFalse("a part that does not shrink does not stop it", q.still); assertEquals(.36f, q.scale, .08f)
  }

  @Test fun withoutAGpuItStopsAfterTwoFrames() {
    val (p, n) = on(400f)
    assertTrue(p.still); assertEquals(2, n)
    assertTrue("the next staff does not try again", StaffPace().still)
  }

  @Test fun oneHiccupAtTheStartIsForgiven() {
    val p = StaffPace()
    p.took(300f); repeat(4) { p.took(7f) }
    assertFalse(p.still); assertEquals(.72f, p.scale, 0f)
  }

  @Test fun aPhoneThatGetsHotDrawsItSmaller() {
    val (p, _) = on(6f)
    repeat(90) { assertEquals(it == 89, p.took(28f)) }
    assertTrue(p.scale < .72f); assertFalse(p.still)
  }
}
