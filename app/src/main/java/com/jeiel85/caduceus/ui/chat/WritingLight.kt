package com.jeiel85.caduceus.ui.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.ui.staff.RailEdge
import com.jeiel85.caduceus.ui.staff.RailX
import com.jeiel85.caduceus.ui.theme.Lume
import com.jeiel85.caduceus.ui.theme.lume

/**
 * While a reply arrives, the agent's light leaves the rail, runs under the line being written and ends
 * at its last letter. It is only there while the server sends, and only under the words, never on them.
 */
internal class WritingLight(private val c: Lume, private val run: State<Float>) {
  private var layout by mutableStateOf<TextLayoutResult?>(null)
  fun laid(l: TextLayoutResult) { layout = l }

  /** For the text whose left edge is [inset] right of where messages start. */
  fun on(inset: Dp): Modifier = Modifier.drawBehind {
    val l = layout ?: return@drawBehind
    val line = l.lineCount - 1; if (line < 0) return@drawBehind
    val x = l.getLineRight(line).coerceIn(0f, size.width); val y = l.getLineBottom(line) - 1.dp.toPx()
    val from = -(RailEdge - RailX + inset).toPx(); val ink = c.agent; val head = Offset(x + 3.dp.toPx(), y)
    drawLine(Brush.horizontalGradient(listOf(ink.copy(alpha = .75f), ink.copy(alpha = .28f), ink), from, head.x), Offset(from, y), head, 1.5.dp.toPx(), StrokeCap.Round)
    val spot = Offset(from + (head.x - from) * run.value, y)
    drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .8f), Color.Transparent), spot, 8.dp.toPx()), 8.dp.toPx(), spot)
    val r = 13.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = if (c.dark) .55f else .35f), Color.Transparent), head, r), r, head)
    drawCircle(if (c.dark) Color.White else ink, 2.6.dp.toPx(), head)
  }
}

@Composable
internal fun rememberWritingLight(on: Boolean): WritingLight? {
  if (!on) return null
  val run = rememberInfiniteTransition(label = "writing").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "run")
  val c = lume
  return remember(c) { WritingLight(c, run) }
}
