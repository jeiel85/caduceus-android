package com.jeiel85.caduceus

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.ui.MainTabPager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The main tab pager under a finger, with fixed event timing (an emulator's injected swipes are
 * timed by when the app reads them, so their release speed is not a finger's).
 */
@RunWith(RobolectricTestRunner::class)
class TabPagerGestureTest {
  @get:Rule val rule = createComposeRule()

  private lateinit var pager: PagerState
  private lateinit var row: ScrollState

  private fun show() {
    rule.setContent {
      pager = rememberPagerState { 4 }
      row = rememberScrollState()
      Box(Modifier.size(400.dp, 600.dp).testTag("pager")) {
        MainTabPager(pager, Modifier.fillMaxSize()) { page ->
          Column(Modifier.fillMaxSize()) {
            Text("page $page")
            if (page == 0) {
              // A sideways-scrolling child (e.g. a wide table) and a short single-line text field.
              Row(Modifier.fillMaxWidth().height(100.dp).horizontalScroll(row).testTag("row")) { Box(Modifier.width(2000.dp).height(100.dp)) }
              BasicTextField("short", {}, singleLine = true, modifier = Modifier.fillMaxWidth().height(60.dp).testTag("field"))
            }
            Box(Modifier.fillMaxSize().testTag("body$page"))
          }
        }
      }
    }
  }

  /** A quarter-width drag on [tag], fast (a flick) or slow. */
  private fun dragLeft(tag: String, fast: Boolean, fraction: Float = 0.25f) {
    rule.onNodeWithTag(tag).performTouchInput {
      swipeLeft(startX = right - 5f, endX = right - 5f - width * fraction, durationMillis = if (fast) 60 else 1500)
    }
    rule.waitForIdle()
  }

  @Test fun aShortFlickMovesToTheNextTab() {
    show()
    dragLeft("body0", fast = true)
    assertEquals(1, pager.settledPage)
  }

  @Test fun aShortSlowDragSnapsBack() {
    show()
    dragLeft("body0", fast = false)
    assertEquals(0, pager.settledPage)
  }

  @Test fun aSlowDragPastHalfwayMoves() {
    show()
    dragLeft("body0", fast = false, fraction = 0.7f)
    assertEquals(1, pager.settledPage)
  }

  @Test fun nothingBeforeTheFirstTab() {
    show()
    rule.onNodeWithTag("body0").performTouchInput { swipeRight(startX = left + 5f, endX = left + 5f + width * 0.4f, durationMillis = 60) }
    rule.waitForIdle()
    assertEquals(0, pager.settledPage)
  }

  @Test fun aSidewaysScrollingChildKeepsItsDrag() {
    show()
    dragLeft("row", fast = true)
    assertEquals("the pager did not move", 0, pager.settledPage)
    assertTrue("the row scrolled", row.value > 0)
  }

  @Test fun aShortTextFieldDoesNotBlockTheSwipe() {
    show()
    dragLeft("field", fast = true)
    assertEquals(1, pager.settledPage)
  }
}
