package com.jeiel85.caduceus.ui.staff

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.ui.theme.Lume
import com.jeiel85.caduceus.ui.theme.lume
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The moving numbers of [StaffStage] for the small, drawn staffs. Read [beat] while drawing to be redrawn. */
internal class StaffMotion(val stage: StaffStage) { var beat by mutableLongStateOf(0L) }

@Composable
internal fun rememberStaffMotion(state: AgentState): StaffMotion {
  val context = LocalContext.current
  val motion = remember { StaffMotion(StaffStage(StaffPose.all(context.assets)).apply { calm = isCalm(context); settle(state) }) }
  val still = LocalInspectionMode.current
  LaunchedEffect(state) {
    motion.stage.state = state
    if (still) return@LaunchedEffect
    // Frames are asked for only while something moves; a staff at rest costs nothing.
    var last = withInfiniteAnimationFrameNanos { it }
    while (true) {
      val now = withInfiniteAnimationFrameNanos { it }
      // 30 a second: these are a few dp wide.
      if (now - last < 30_000_000L) continue
      val f = motion.stage.step(((now - last) / 1e9f).coerceAtMost(.1f)); last = now
      motion.beat = now
      if (!f.moving) break
    }
  }
  return motion
}

/** The staff as small as an icon: the same gestures, drawn with strokes. */
@Composable
fun StaffMark(state: AgentState, size: Dp, modifier: Modifier = Modifier) {
  val motion = rememberStaffMotion(state); val c = lume
  Canvas(modifier.size(size)) { motion.beat; mark(motion.stage.frame, c) }
}

private fun DrawScope.mark(f: StaffFrame, c: Lume) {
  val u = size.height * .32f; val cx = size.width / 2; val top = size.height * .2f; val foot = size.height * .98f
  val grey = f.veil.coerceIn(0f, 1f); fun tone(x: Color) = lerp(x, c.faint, grey)
  val on = (.35f + .65f * f.power).coerceIn(0f, 1f) * (1f - .45f * grey)
  val thick = (size.height * .035f).coerceAtLeast(1f)
  // wings
  for (side in listOf(-1f, 1f)) for (k in 0..3) {
    val q = k / 3f; val open = -.95f + 1.2f * q + f.beat * .1f; val shut = 1.1f + .3f * q
    val a = shut + (open - shut) * f.wing.coerceIn(0f, 1f); val len = u * (1.35f - .5f * q)
    val from = Offset(cx + side * thick * .6f, top + u * .2f); val to = from + Offset(side * cos(a) * len, sin(a) * len)
    val bend = from + Offset(side * cos(a - .28f) * len * .6f, sin(a - .28f) * len * .6f)
    val path = Path().apply { moveTo(from.x, from.y); quadraticTo(bend.x, bend.y, to.x, to.y) }
    drawPath(path, tone(c.rod).copy(alpha = on * (.95f - .5f * q)), style = Stroke(thick * .8f, cap = StrokeCap.Round))
  }
  // rod, lit from the foot while connecting
  val lit = foot - (foot - top) * f.lit.coerceIn(0f, 1f)
  drawLine(tone(c.rod).copy(alpha = .25f), Offset(cx, top), Offset(cx, foot), thick, StrokeCap.Round)
  drawLine(tone(c.rod).copy(alpha = on), Offset(cx, lit), Offset(cx, foot), thick * 1.25f, StrokeCap.Round)
  // streams
  val from = top + u * .35f
  for (s in 0..1) {
    val path = Path(); var y = maxOf(from, lit); var first = true
    while (y <= foot) {
      val n = (y - top) / u; val open = ((n - .3f) / .35f).coerceIn(0f, 1f)
      val x = cx + sin(f.turn + s * PI.toFloat() + n * f.coil.coerceAtLeast(.6f) * 2 * PI.toFloat()) * u * (.3f + f.spread * .5f) * open
      if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
      y += size.height / 28f
    }
    val ink = lerp(tone(if (s == 0) c.you else c.agent), c.gate, f.gate)
    drawPath(path, ink.copy(alpha = on), style = Stroke(thick * 1.2f, cap = StrokeCap.Round, pathEffect = if (f.scatter > .5f) PathEffect.dashPathEffect(floatArrayOf(thick * .9f, thick * 2.4f)) else null))
  }
  if (f.gate > .05f) drawCircle(c.gate.copy(alpha = f.gate), thick * (1.7f + .7f * f.breath), Offset(cx, top + u * (f.gateAt + StaffStage.GATE_KNOT)))
  drawCircle(Brush.radialGradient(listOf(tone(c.rod).copy(alpha = .5f * f.orb.coerceIn(0f, 1f)), Color.Transparent), Offset(cx, top - thick), u * .7f), u * .7f, Offset(cx, top - thick))
  drawCircle(lerp(tone(c.rod), if (c.dark) Color.White else c.rod, .35f).copy(alpha = .45f + .55f * on), thick * 2f, Offset(cx, top - thick))
}

/** Where the rail stands: content beside it starts at [RailEdge]. */
val RailX = 22.dp
val RailEdge = 44.dp

/**
 * The staff as a line down the side of a list or a conversation. It stands still while what hangs on
 * it scrolls past. With [state] it moves as the agent does; without, it is only the line.
 */
@Composable
fun Rail(modifier: Modifier = Modifier, state: AgentState? = null, x: Dp = RailX) {
  val c = lume
  val motion = rememberStaffMotion(state ?: AgentState(Mood.REST))
  // Beside words that are being read it stays in the background; it comes forward while the agent does something.
  val near by animateFloatAsState(if (state?.mood == Mood.REST) 0f else 1f, tween(600), label = "near")
  Canvas(modifier.fillMaxSize()) { motion.beat; rail(motion.stage.frame, c, x.toPx(), strong = state != null, near) }
}

private fun DrawScope.rail(f: StaffFrame, c: Lume, x: Float, strong: Boolean, near: Float) {
  val h = size.height; if (h <= 0f) return
  val grey = f.veil.coerceIn(0f, 1f)
  fun fade(ink: Color, a: Float) = Brush.verticalGradient(0f to ink.copy(alpha = 0f), (28.dp.toPx() / h).coerceAtMost(.3f) to ink.copy(alpha = a), (1f - 40.dp.toPx() / h).coerceAtLeast(.7f) to ink.copy(alpha = a), 1f to ink.copy(alpha = 0f))
  val power = if (strong) f.power.coerceIn(.2f, 1f) * (.34f + .66f * near) else .45f
  drawLine(fade(lerp(c.rod, c.faint, grey), if (c.dark) .28f + .5f * power else .3f + .35f * power), Offset(x, 0f), Offset(x, h), 1.5.dp.toPx())
  if (!strong) return
  val amp = (3.5f + 4.5f * f.spread).coerceAtMost(7.5f).dp.toPx(); val wave = 2 * PI.toFloat() / (104.dp.toPx() / (.5f + f.coil))
  val step = 5.dp.toPx()
  for (s in 0..1) {
    val ink = lerp(lerp(if (s == 0) c.you else c.agent, c.faint, grey), c.gate, f.gate)
    fun at(y: Float) = x + sin(f.turn + s * PI.toFloat() + y * wave) * amp
    val path = Path().apply { moveTo(at(0f), 0f); var y = step; while (y <= h) { lineTo(at(y), y); y += step } }
    val dash = if (f.scatter > .5f) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 9.dp.toPx())) else null
    if (c.dark && near > .05f) drawPath(path, fade(ink, (.10f + .14f * power) * near), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
    drawPath(path, fade(ink, .22f + .1f * near + .63f * power), style = Stroke((if (f.gate > .5f) 2f else 1.5f).dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
    if (f.packets > .3f && near > .5f) {
      val gap = 168.dp.toPx(); var y = ((f.flow * -15f).dp.toPx() + s * gap / 2).mod(gap)
      while (y < h) {
        val spot = Offset(at(y), y); val edge = (minOf(y, h - y) / 50.dp.toPx()).coerceIn(0f, 1f) * f.packets
        drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .7f * edge), Color.Transparent), spot, 9.dp.toPx()), 9.dp.toPx(), spot)
        drawCircle((if (c.dark) Color.White else ink).copy(alpha = .9f * edge), 1.8.dp.toPx(), spot)
        y += gap
      }
    }
  }
}

/** A thread of light lying across, with both streams locked in the middle: the edge of everything that waits for the user. */
@Composable
fun GateLine(modifier: Modifier = Modifier, ink: Color = lume.gate) {
  val motion = rememberStaffMotion(AgentState(Mood.ASK)); val dark = lume.dark
  Canvas(modifier) {
    motion.beat
    val f = motion.stage.frame; val y = size.height / 2; val cx = size.width / 2; val amp = size.height * .3f
    drawLine(Brush.horizontalGradient(listOf(Color.Transparent, ink, ink, Color.Transparent)), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
    val half = 74.dp.toPx().coerceAtMost(size.width * .3f)
    for (s in 0..1) {
      val path = Path(); var x = -half
      while (x <= half) {
        val yy = y + sin(x / half * 2 * PI.toFloat() + s * PI.toFloat()) * amp * cos(x / half * PI.toFloat() / 2)
        if (x == -half) path.moveTo(cx + x, yy) else path.lineTo(cx + x, yy); x += 3.dp.toPx()
      }
      if (dark) drawPath(path, ink.copy(alpha = .22f), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
      drawPath(path, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
    val r = (15f + 7f * f.breath).dp.toPx()
    drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .75f), Color.Transparent), Offset(cx, y), r), r, Offset(cx, y))
    drawCircle(if (dark) Color(0xFFFFF1E8) else ink, 3.5.dp.toPx(), Offset(cx, y))
  }
}
