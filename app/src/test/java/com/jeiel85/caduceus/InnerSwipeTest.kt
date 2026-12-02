package com.jeiel85.caduceus

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.ui.InnerSwipeGuard
import com.jeiel85.caduceus.ui.KeepSidewaysDrag
import com.jeiel85.caduceus.ui.MainTabPager
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A tab that pages sideways itself (the Tasks tab, docs/DESIGN.md §3.9) inside the main tab pager:
 * the tab's own pages move first, and one drag never moves both.
 */
@RunWith(RobolectricTestRunner::class)
class InnerSwipeTest {
  @get:Rule val rule = createComposeRule()

  private lateinit var tabs: PagerState
  private lateinit var inner: PagerState

  /** Three tabs; the middle one holds a row of chips that all fit and three pages of its own. */
  private fun show(innerPage: Int = 0, guarded: Boolean = true) {
    rule.setContent {
      tabs = rememberPagerState(initialPage = 1) { 3 }
      inner = rememberPagerState(initialPage = innerPage) { 3 }
      val guard = remember { InnerSwipeGuard(tabs, 400f) }
      Box(Modifier.size(400.dp, 600.dp)) {
        MainTabPager(tabs, Modifier.fillMaxSize()) { page ->
          if (page != 1) Box(Modifier.fillMaxSize()) else Column(Modifier.fillMaxSize().then(if (guarded) Modifier.nestedScroll(guard) else Modifier)) {
            Row(Modifier.fillMaxWidth().height(60.dp).nestedScroll(KeepSidewaysDrag).horizontalScroll(rememberScrollState()).testTag("chips")) {
              Box(Modifier.width(200.dp).height(60.dp))
            }
            HorizontalPager(inner, Modifier.fillMaxSize().testTag("inner")) { Box(Modifier.fillMaxSize()) }
          }
        }
      }
    }
  }

  private fun dragLeft(tag: String, fraction: Float, fast: Boolean) {
    rule.onNodeWithTag(tag).performTouchInput {
      swipeLeft(startX = right - 5f, endX = right - 5f - width * fraction, durationMillis = if (fast) 60 else 1500)
    }
    rule.waitForIdle()
  }

  @Test fun aFlickTurnsTheInnerPageNotTheTab() {
    show()
    dragLeft("inner", 0.25f, fast = true)
    assertEquals(1, inner.settledPage)
    assertEquals(1, tabs.settledPage)
  }

  @Test fun aDragPastTheLastInnerPageStopsThere() {
    show(innerPage = 1)
    // Longer than a page: the inner pager reaches its last page and the rest of the drag is dropped.
    dragLeft("inner", 1.8f, fast = false)
    assertEquals(2, inner.settledPage)
    assertEquals("the tab stayed", 1, tabs.settledPage)
  }

  @Test fun withoutTheGuardTheSameDragTurnsTheTabToo() {
    show(innerPage = 1, guarded = false)
    dragLeft("inner", 1.8f, fast = false)
    assertEquals(2, tabs.settledPage)
  }

  @Test fun fromTheLastInnerPageTheNextTabOpens() {
    show(innerPage = 2)
    dragLeft("inner", 0.25f, fast = true)
    assertEquals(2, tabs.settledPage)
  }

  @Test fun fromTheFirstInnerPageThePreviousTabOpens() {
    show()
    rule.onNodeWithTag("inner").performTouchInput { swipeRight(startX = left + 5f, endX = left + 5f + width * 0.25f, durationMillis = 60) }
    rule.waitForIdle()
    assertEquals(0, tabs.settledPage)
  }

  @Test fun aDragOnTheChipRowNeverTurnsTheTab() {
    show()
    dragLeft("chips", 0.5f, fast = true)
    assertEquals(1, tabs.settledPage)
    assertEquals(0, inner.settledPage)
  }
}
