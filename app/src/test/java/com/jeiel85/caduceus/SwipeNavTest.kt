package com.jeiel85.caduceus

import com.jeiel85.caduceus.ui.SwipeStep
import com.jeiel85.caduceus.ui.swipeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One-hand navigation: which page a sideways swipe on the main screen opens. */
class SwipeNavTest {
  private val cats = listOf(null, "default", "dev", "writer")

  @Test fun tabsStepWithoutWrapping() {
    assertEquals(SwipeStep.ToTab(1), swipeStep(0, 4, +1, null, null))
    assertEquals(SwipeStep.ToTab(2), swipeStep(3, 4, -1, null, null))
    assertNull("nothing before the first tab", swipeStep(0, 4, -1, null, null))
    assertNull("nothing after the last tab", swipeStep(3, 4, +1, null, null))
  }

  @Test fun chatTabWalksItsCategoriesThenLeavesAtEitherEnd() {
    assertEquals(SwipeStep.ToCategory("default"), swipeStep(1, 4, +1, cats, null))
    assertEquals(SwipeStep.ToCategory("writer"), swipeStep(1, 4, +1, cats, "dev"))
    assertEquals(SwipeStep.ToCategory(null), swipeStep(1, 4, -1, cats, "default"))
    assertEquals("past the last category: the next tab", SwipeStep.ToTab(2), swipeStep(1, 4, +1, cats, "writer"))
    assertEquals("before \"All\": the previous tab", SwipeStep.ToTab(0), swipeStep(1, 4, -1, cats, null))
    assertEquals("a filter no longer listed counts as All", SwipeStep.ToCategory("default"), swipeStep(1, 4, +1, cats, "gone"))
  }
}
