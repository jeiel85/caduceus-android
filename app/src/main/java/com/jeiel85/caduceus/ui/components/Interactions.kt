package com.jeiel85.caduceus.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Springy shrink while pressed. Pass the same [interaction] to the clickable it decorates. */
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.96f): Modifier = composed {
  val isPressed by interaction.collectIsPressedAsState()
  val scale by animateFloatAsState(if (isPressed) pressed else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium), label = "press")
  graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Haptic shortcuts used across the app: a light tick for taps and a firmer one for confirms. */
class Haptics(private val perform: (HapticFeedbackType) -> Unit) {
  fun tick() = perform(HapticFeedbackType.TextHandleMove)
  fun confirm() = perform(HapticFeedbackType.LongPress)
}

@Composable
fun rememberHaptics(): Haptics {
  val h = LocalHapticFeedback.current
  return remember(h) { Haptics { h.performHapticFeedback(it) } }
}

/** A soft moving highlight used as a loading placeholder. */
@Composable
fun shimmerBrush(): Brush {
  val base = MaterialTheme.colorScheme.surfaceContainer
  val hi = MaterialTheme.colorScheme.surfaceContainerHighest
  val t = rememberInfiniteTransition(label = "shimmer")
  val x by t.animateFloat(-400f, 1200f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x")
  return Brush.linearGradient(listOf(base, hi, base), start = androidx.compose.ui.geometry.Offset(x, 0f), end = androidx.compose.ui.geometry.Offset(x + 400f, 200f))
}

/** Card-shaped skeleton rows shown while a list loads for the first time. */
@Composable
fun SkeletonList(rows: Int = 4, height: Dp = 76.dp, modifier: Modifier = Modifier) {
  val brush = shimmerBrush()
  Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    repeat(rows) { Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(20.dp)).background(brush)) }
  }
}

/** Counts up to [value] the first time it shows and whenever it changes. */
@Composable
fun CountUpText(value: Double, format: (Double) -> String, style: TextStyle, color: Color = Color.Unspecified) {
  val anim = remember { Animatable(0f) }
  LaunchedEffect(value) { anim.animateTo(value.toFloat(), tween(900)) }
  Text(format(anim.value.toDouble()), style = style, color = color)
}

/** A blinking caret shown at the end of a streaming reply. */
@Composable
fun StreamingCaret() {
  val t = rememberInfiniteTransition(label = "caret")
  val a by t.animateFloat(1f, 0f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "a")
  Box(Modifier.padding(top = 4.dp).height(18.dp).width(3.dp).alpha(a).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
}

/** Slowly breathing glow behind hero cards. */
@Composable
fun breathingAlpha(min: Float = 0.35f, max: Float = 0.8f): Float {
  val t = rememberInfiniteTransition(label = "breath")
  val a by t.animateFloat(min, max, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "a")
  return a
}

/** Swipe a row right-to-left to reveal a red delete action; [onSwiped] decides what happens (e.g. a confirm). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SwipeRow(onSwiped: () -> Unit, content: @Composable () -> Unit) {
  val haptics = rememberHaptics()
  val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
    confirmValueChange = { v ->
      if (v == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart) { haptics.confirm(); onSwiped() }
      false // snap back; the confirm dialog does the deleting
    },
    positionalThreshold = { it * 0.35f },
  )
  androidx.compose.material3.SwipeToDismissBox(
    state = state, enableDismissFromStartToEnd = false,
    backgroundContent = {
      // Only while swiping: at rest it would show as a thin red rim around cards with rounder corners.
      if (state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
      val progress = state.progress.coerceIn(0f, 1f)
      Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f + 0.6f * progress)).padding(horizontal = 24.dp),
        contentAlignment = androidx.compose.ui.Alignment.CenterEnd,
      ) {
        androidx.compose.material3.Icon(
          androidx.compose.material.icons.Icons.Filled.Delete, androidx.compose.ui.res.stringResource(com.jeiel85.caduceus.R.string.swipe_delete),
          tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.graphicsLayer { scaleX = 0.8f + 0.4f * progress; scaleY = scaleX },
        )
      }
    },
  ) { content() }
}
