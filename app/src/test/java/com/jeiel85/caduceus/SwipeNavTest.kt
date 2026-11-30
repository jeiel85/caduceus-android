package com.jeiel85.caduceus

import com.jeiel85.caduceus.ui.swipeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One-hand navigation: which tab a sideways swipe on the main screen opens. */
class SwipeNavTest {
  @Test fun tabsStepWithoutWrapping() {
    assertEquals(1, swipeStep(0, 4, +1))
    assertEquals(2, swipeStep(3, 4, -1))
    assertNull("nothing before the first tab", swipeStep(0, 4, -1))
    assertNull("nothing after the last tab", swipeStep(3, 4, +1))
  }

  @Test fun chatTabHasNoCategoriesAnyMore() {
    // Since the bot list (D-016) the chat tab is one page: a swipe there leaves it like any other tab.
    assertEquals(2, swipeStep(1, 4, +1))
    assertEquals(0, swipeStep(1, 4, -1))
  }
}
