package com.jeiel85.caduceus.ui.chat

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.ui.components.Haptics
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Drag a message to the left to answer it, as in Telegram and WhatsApp. A reply arrow comes in from the right edge;
 * past the trigger point it fills in with a firm tick, and letting go there picks the message. Going back under the
 * point before letting go cancels. Screen readers get the same thing as a "Reply" action.
 *
 * Sideways scrollers inside the message (code blocks, wide tables) keep their drag: they take it first.
 */
@Composable
fun SwipeToReply(enabled: Boolean, haptics: Haptics, onReply: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  val density = LocalDensity.current
  val trigger = with(density) { TRIGGER.toPx() }
  val reach = with(density) { REACH.toPx() }
  // The finger's travel, and where the row is drawn: 1:1 up to the trigger point, then with growing resistance.
  var travel by remember { mutableFloatStateOf(0f) }
  var shown by remember { mutableFloatStateOf(0f) }
  var armed by remember { mutableStateOf(false) }
  var settle by remember { mutableStateOf<Job?>(null) }
  val scope = rememberCoroutineScope()
  val reply by rememberUpdatedState(onReply)
  val label = stringResource(R.string.chat_reply)
  Box(
    modifier
      .semantics { if (enabled) customActions = listOf(CustomAccessibilityAction(label) { reply(); true }) }
      .draggable(
        state = rememberDraggableState { d ->
          travel = (travel + d).coerceAtMost(0f)
          shown = -rubber(-travel, trigger, reach)
          val nowArmed = -travel >= trigger
          if (nowArmed != armed) { armed = nowArmed; if (nowArmed) haptics.confirm() }
        },
        orientation = Orientation.Horizontal,
        enabled = enabled,
        onDragStarted = { settle?.cancel(); travel = shown },
        onDragStopped = {
          if (armed) reply()
          armed = false
          travel = 0f
          settle = scope.launch {
            animate(shown, 0f, animationSpec = spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) { v, _ -> shown = v }
          }
        },
      ),
  ) {
    if (shown < 0f) {
      val progress = (-shown / trigger).coerceIn(0f, 1f)
      val scheme = MaterialTheme.colorScheme
      Box(
        Modifier.align(Alignment.CenterEnd)
          .graphicsLayer { translationX = (ICON_SLOT.toPx() + shown).coerceAtLeast(0f); alpha = progress; scaleX = 0.6f + 0.4f * progress; scaleY = scaleX }
          .size(32.dp).clip(CircleShape).background(if (armed) scheme.primary else scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
      ) {
        Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.size(18.dp), tint = if (armed) scheme.onPrimary else scheme.onSurfaceVariant)
      }
    }
    Box(Modifier.offset { IntOffset(shown.roundToInt(), 0) }) { content() }
  }
}

/** How far the row moves for [pull] px of finger travel: all of it up to [trigger], then less and less, never past [reach]. */
internal fun rubber(pull: Float, trigger: Float, reach: Float): Float {
  if (pull <= trigger) return pull.coerceAtLeast(0f)
  val room = reach - trigger
  val extra = pull - trigger
  return trigger + room * extra / (extra + room)
}

private val TRIGGER = 64.dp
private val REACH = 96.dp
private val ICON_SLOT = 44.dp
