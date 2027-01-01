package com.jeiel85.caduceus.ui.staff

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.ui.theme.lume

/** The picture under the moving staff; the store-picture test puts sharper ones here (tools/staff/preview.py). */
val LocalStaffStill = staticCompositionLocalOf<(@Composable (Mood, Boolean) -> Painter)?> { null }

/** The size the still pictures were drawn for (tools/staff/stills.py). */
object StaffSheet {
  const val WIDTH = 900f
  const val HEIGHT = 470f
  const val PHONE = 412f
  /** The staff in an area [w] x [h] dp: as on the sheet, scaled to the height and centred. */
  fun place(w: Float, h: Float): StaffPlace {
    val k = h / HEIGHT
    return StaffPlace(x = w / 2, orb = 139f * k, foot = 541f * k, unit = 156f * k, fadeFrom = 130f * k, fadeTo = 0f)
  }
}

@DrawableRes private fun still(mood: Mood, dark: Boolean): Int = when (mood) {
  Mood.REST -> if (dark) R.drawable.staff_rest_night else R.drawable.staff_rest_day
  Mood.THINK -> if (dark) R.drawable.staff_think_night else R.drawable.staff_think_day
  Mood.WORK -> if (dark) R.drawable.staff_work_night else R.drawable.staff_work_day
  Mood.WRITE -> if (dark) R.drawable.staff_write_night else R.drawable.staff_write_day
  Mood.ASK -> if (dark) R.drawable.staff_ask_night else R.drawable.staff_ask_day
  Mood.LINK -> if (dark) R.drawable.staff_link_night else R.drawable.staff_link_day
  Mood.LOST -> if (dark) R.drawable.staff_lost_night else R.drawable.staff_lost_day
  Mood.UNKNOWN -> if (dark) R.drawable.staff_unknown_night else R.drawable.staff_unknown_day
}

/**
 * The staff of light, acting out [state]. A still picture of the same state is under it all the time:
 * it shows first, and stays when the phone cannot draw the moving one. It is decoration for the
 * words next to it, which say the same: a screen reader is not told about it.
 */
@Composable
fun Staff(state: AgentState, modifier: Modifier = Modifier) {
  val dark = lume.dark
  val context = LocalContext.current
  val sharper = LocalStaffStill.current
  BoxWithConstraints(modifier, contentAlignment = Alignment.TopCenter) {
    val place = StaffSheet.place(maxWidth.value, maxHeight.value)
    var covered by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(sharper != null) }
    if (!covered || failed) Crossfade(state.mood to dark, animationSpec = tween(450), label = "still") { (mood, night) ->
      // Lower and wider than the sheet (a phone on its side): the whole height of it, its two ends fading into the ground.
      val wide = maxWidth / maxHeight > StaffSheet.WIDTH / StaffSheet.HEIGHT
      Image(
        sharper?.invoke(mood, night) ?: painterResource(still(mood, night)), null, Modifier.fillMaxSize().then(if (wide) Modifier.fadedEnds() else Modifier),
        contentScale = if (wide) ContentScale.FillHeight else ContentScale.Crop, alignment = Alignment.Center,
      )
    }
    if (!failed) {
      val stage = remember { StaffStage(StaffPose.all(context.assets)).apply { calm = isCalm(context); settle(state) } }
      val view = remember { StaffView(context, stage, onReady = { covered = true }, onFail = { failed = true; covered = false }) }
      LaunchedEffect(state) { stage.state = state; view.wake() }
      val owner = LocalLifecycleOwner.current
      DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e ->
          if (e == Lifecycle.Event.ON_RESUME) { stage.calm = isCalm(context); view.play(true) } else if (e == Lifecycle.Event.ON_PAUSE) view.play(false)
        }
        owner.lifecycle.addObserver(watch)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.play(true)
        onDispose { owner.lifecycle.removeObserver(watch); view.play(false) }
      }
      DisposableEffect(view) { onDispose { view.release() } }
      Box(Modifier.fillMaxSize()) { AndroidView({ view }, Modifier.fillMaxSize(), update = { it.set(place, dark) }) }
    }
  }
}

private fun Modifier.fadedEnds() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
  drawContent()
  val w = size.height * StaffSheet.WIDTH / StaffSheet.HEIGHT; val x = (size.width - w) / 2
  drawRect(Brush.horizontalGradient(0f to Color.Transparent, .28f to Color.Black, .72f to Color.Black, 1f to Color.Transparent, startX = x, endX = x + w), blendMode = BlendMode.DstIn)
}

/** Animations turned off in the system settings, battery saver on, or a GPU too slow for it: gestures change, nothing keeps moving. */
internal fun isCalm(context: Context): Boolean =
  StaffPace.tooSlow || Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
    context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
