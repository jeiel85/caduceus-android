package com.jeiel85.caduceus.ui

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import kotlin.math.floor

/*
 * One-hand navigation (docs/DESIGN.md §3.8): the main tabs sit in a HorizontalPager, so a sideways
 * drag moves the pages under the finger (the next tab is already drawn) and a release settles by
 * distance and speed. The bottom bar's indicator pill follows the same scroll position.
 */

/**
 * The main tabs' pager. The neighbouring pages stay composed, so a drag shows the next tab already
 * drawn. A release settles by Material's pager rule: a fling goes to the next page, a slow release
 * goes to whichever page fills more of the screen. Children that scroll sideways themselves get the
 * drag first; the pager takes only what they leave.
 */
@Composable
internal fun MainTabPager(state: PagerState, modifier: Modifier = Modifier, page: @Composable (Int) -> Unit) {
  HorizontalPager(state, modifier, beyondViewportPageCount = 1) { page(it) }
}

/**
 * Where the bottom bar's indicator pill is centered for pager [position] (current page plus its
 * offset fraction): between the two tab icons it lies between. [centers] are the icons' centers,
 * [Offset.Unspecified] until measured; null = nothing to draw yet.
 */
internal fun indicatorCenter(centers: List<Offset>, position: Float): Offset? {
  if (centers.isEmpty()) return null
  val p = position.coerceIn(0f, (centers.size - 1).toFloat())
  val from = floor(p).toInt()
  val to = minOf(from + 1, centers.size - 1)
  val fraction = p - from
  val a = centers[from].takeIf { it.isSpecified } ?: return null
  if (fraction == 0f) return a
  val b = centers[to].takeIf { it.isSpecified } ?: return null
  return lerp(a, b, fraction)
}

/**
 * The tab the title, the bottom bar and the FAB show: under a finger, the page that fills most of
 * the screen; otherwise (a fling or a tapped tab animating there) the page being settled to, so a
 * tap from the first to the last tab does not flash the tabs in between.
 */
internal fun shownPage(dragged: Boolean, currentPage: Int, targetPage: Int): Int = if (dragged) currentPage else targetPage
