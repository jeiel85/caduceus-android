package com.jeiel85.caduceus

import androidx.compose.ui.geometry.Offset
import com.jeiel85.caduceus.ui.indicatorCenter
import com.jeiel85.caduceus.ui.shownPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One-hand navigation: the pager-driven indicator and which tab the chrome shows. */
class TabPagerTest {
  private val centers = listOf(Offset(50f, 20f), Offset(150f, 20f), Offset(250f, 20f), Offset(350f, 20f))

  @Test fun indicatorSitsOnASettledTab() {
    assertEquals(Offset(50f, 20f), indicatorCenter(centers, 0f))
    assertEquals(Offset(350f, 20f), indicatorCenter(centers, 3f))
  }

  @Test fun indicatorFollowsTheDragBetweenTabs() {
    assertEquals(Offset(175f, 20f), indicatorCenter(centers, 1.25f))
    assertEquals(Offset(325f, 20f), indicatorCenter(centers, 2.75f))
  }

  @Test fun indicatorStaysInsideTheBar() {
    // Overscroll past either end must not draw the pill off the bar.
    assertEquals(Offset(50f, 20f), indicatorCenter(centers, -0.3f))
    assertEquals(Offset(350f, 20f), indicatorCenter(centers, 3.4f))
  }

  @Test fun noIndicatorBeforeTheIconsAreMeasured() {
    assertNull(indicatorCenter(emptyList(), 0f))
    assertNull(indicatorCenter(listOf(Offset(50f, 20f), Offset.Unspecified), 0.5f))
    assertEquals("a measured tab alone is enough", Offset(50f, 20f), indicatorCenter(listOf(Offset(50f, 20f), Offset.Unspecified), 0f))
  }

  @Test fun shownTabUnderTheFingerIsTheBiggerPage() {
    assertEquals(1, shownPage(dragged = true, currentPage = 1, targetPage = 2))
  }

  @Test fun shownTabWhileSettlingIsTheTarget() {
    // A tap from the first to the last tab: the title goes straight there, not through 1 and 2.
    assertEquals(3, shownPage(dragged = false, currentPage = 1, targetPage = 3))
  }
}
