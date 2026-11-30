package com.jeiel85.caduceus.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The tab a horizontal swipe on the main screen goes to (one-hand navigation, docs/DESIGN.md §3.8):
 * [step] +1 = the next tab (the finger moved toward the start edge), -1 = the previous one. Null =
 * nothing that way (no wrap-around). The chat tab has no categories of its own since the bot list
 * (D-016), so every swipe moves between tabs.
 */
internal fun swipeStep(tab: Int, tabCount: Int, step: Int): Int? = (tab + step).takeIf { it in 0 until tabCount }

/**
 * A horizontal swipe anywhere on this element calls [onStep] with +1 / -1 (see [swipeStep]); the
 * content follows the finger a little meanwhile. Children that scroll sideways themselves keep
 * their own drags, and vertical scrolling is untouched.
 */
@Composable
internal fun Modifier.swipeSteps(onStep: (Int) -> Unit): Modifier {
  val density = LocalDensity.current
  val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
  val distance = with(density) { 72.dp.toPx() }
  val flingSpeed = with(density) { 700.dp.toPx() }
  val scope = rememberCoroutineScope()
  val step by rememberUpdatedState(onStep)
  var shift by remember { mutableFloatStateOf(0f) }
  fun settle() { scope.launch { animate(shift, 0f) { v, _ -> shift = v } } }
  return this
    .pointerInput(rtl) {
      val tracker = VelocityTracker()
      var dx = 0f
      detectHorizontalDragGestures(
        onDragStart = { dx = 0f; tracker.resetTracking() },
        onDragEnd = {
          val v = tracker.calculateVelocity().x
          val toStart = dx <= -distance || (dx < 0 && v <= -flingSpeed)
          val toEnd = dx >= distance || (dx > 0 && v >= flingSpeed)
          val dir = if (toStart) 1 else if (toEnd) -1 else 0
          if (dir != 0) step(if (rtl) -dir else dir)
          settle()
        },
        onDragCancel = { settle() },
      ) { change, amount ->
        change.consume()
        dx += amount
        tracker.addPosition(change.uptimeMillis, change.position)
        shift = dx * 0.3f
      }
    }
    .graphicsLayer { translationX = shift }
}
