package com.jeiel85.caduceus.ui

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.ceil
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
 * For a tab whose content pages sideways itself (the Tasks tab's groups and columns): one drag moves
 * either that content or the main tabs, never both. Without it, a drag that reaches the content's
 * last page carries on into the next tab. A drag that starts where the content cannot move still
 * reaches the main tabs. Put on an ancestor of the content, inside the tab's page.
 *
 * Such a drag moves [tabs] through nested scrolling, and a pager takes no fling from its children
 * (the release speed is dropped, so a flick snapped back to the same tab). The guard settles [tabs]
 * itself for a release faster than [minFling] px/s: on to the tab the flick points at.
 */
internal class InnerSwipeGuard(private val tabs: PagerState, private val minFling: Float) : NestedScrollConnection {
  private var moved = false

  override suspend fun onPreFling(available: Velocity): Velocity {
    val offset = tabs.currentPageOffsetFraction
    if (moved || offset == 0f || abs(available.x) < minFling) return Velocity.Zero
    // A finger moving left (negative speed) brings in the next tab.
    val position = tabs.currentPage + offset
    val target = (if (available.x < 0) ceil(position) else floor(position)).toInt().coerceIn(0, tabs.pageCount - 1)
    tabs.animateScrollToPage(target)
    return Velocity(available.x, 0f)
  }

  override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
    if (consumed.x != 0f) moved = true
    return if (moved) Offset(available.x, 0f) else Offset.Zero
  }

  override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
    // The drag is over (a release without speed ends here too).
    val was = moved
    moved = false
    return if (was) Velocity(available.x, 0f) else Velocity.Zero
  }
}

/**
 * For a row of chips inside a tab: a sideways drag on it never turns the main tabs. A row whose chips
 * all fit cannot scroll, so every drag on it would otherwise go to the tabs.
 */
internal object KeepSidewaysDrag : NestedScrollConnection {
  override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = Offset(available.x, 0f)
  override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = Velocity(available.x, 0f)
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
