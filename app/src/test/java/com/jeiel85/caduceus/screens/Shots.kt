package com.jeiel85.caduceus.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Insets
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.jeiel85.caduceus.ui.staff.LocalStaffStill
import com.jeiel85.caduceus.ui.theme.CaduceusTheme
import com.jeiel85.caduceus.ui.theme.ThemeMode
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** One size and look of a screen. [name] ends the file name. */
data class Look(
  val name: String, val w: Int = 412, val h: Int = 915, val dpi: Int = 420, val font: Float = 1f, val dark: Boolean = true, val lang: String = "ko", val bar: Int = 24, val nav: Int = 24, val sharp: Boolean = false,
)

/**
 * Draws real screens on the PC (Robolectric, native graphics). The plain test run draws every scene small
 * and only checks that it can be drawn; `-Pshots=<scene,…|all>` writes pictures to app/build/shots
 * (`-Plooks=night,day,big,small,tab` picks the looks).
 */
object Shots {
  val asked: List<String> = System.getProperty("shots").orEmpty().split(',').filter { it.isNotBlank() }
  private val dir = File(System.getProperty("shots.dir") ?: "build/shots").apply { mkdirs() }
  private val stills = File(System.getProperty("shots.stills") ?: "build/stills")

  val LOOKS = listOf(
    Look("night"), Look("day", dark = false), Look("big", w = 360, h = 740, dpi = 320, font = 2f), Look("bigday", w = 360, h = 740, dpi = 320, font = 2f, dark = false), Look("small", w = 360, h = 640, dpi = 320),
    Look("tab", w = 800, h = 1280, dpi = 240), Look("tabday", w = 800, h = 1280, dpi = 240, dark = false), Look("land", w = 891, h = 411, dpi = 240), Look("en", lang = "en"), Look("enday", lang = "en", dark = false),
    Look("store", h = 800, dpi = 420), Look("storeday", h = 800, dpi = 420, dark = false), Look("storeen", h = 800, dpi = 420, lang = "en"), Look("storeenday", h = 800, dpi = 420, dark = false, lang = "en"),
  )

  fun draw(rule: ComposeTestRule, scene: String, look: Look, save: Boolean, act: (ComponentActivity) -> Unit = {}, content: @Composable () -> Unit) {
    RuntimeEnvironment.setQualifiers("${if (look.lang == "ko") "ko-rKR" else "en-rUS"}-w${look.w}dp-h${look.h}dp-${if (look.dark) "night" else "notnight"}-${look.dpi}dpi")
    RuntimeEnvironment.setFontScale(look.font)
    java.util.Locale.setDefault(java.util.Locale.forLanguageTag(if (look.lang == "ko") "ko-KR" else "en-US"))
    val app = ApplicationProvider.getApplicationContext<Application>()
    shadowOf(app.packageManager).addOrUpdateActivity(
      android.content.pm.ActivityInfo().apply { packageName = app.packageName; name = ComponentActivity::class.java.name; theme = com.jeiel85.caduceus.R.style.Theme_Caduceus; exported = true },
    )
    val d = look.dpi / 160f
    // Time is moved by hand: some scenes never come to rest.
    rule.mainClock.autoAdvance = false
    ActivityScenario.launch(ComponentActivity::class.java).use { sc ->
      sc.onActivity { a ->
        a.enableEdgeToEdge()
        a.setContent {
          CompositionLocalProvider(LocalStaffStill provides if (save && stills.isDirectory) { m, night -> BitmapPainter(BitmapFactory.decodeFile(File(stills, "staff_${m.pose}_${if (night) "night" else "day"}.png").path).asImageBitmap()) } else null) {
            CaduceusTheme(if (look.dark) ThemeMode.DARK else ThemeMode.LIGHT) { content() }
          }
        }
      }
      fun insets() = sc.onActivity {
        it.window.decorView.dispatchApplyWindowInsets(
          WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(), Insets.of(0, (look.bar * d).toInt(), 0, 0)).setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, (look.nav * d).toInt())).build(),
        )
      }
      insets(); rule.mainClock.advanceTimeBy(1600); insets(); rule.mainClock.advanceTimeBy(400)
      sc.onActivity(act)
      rule.mainClock.advanceTimeBy(1200); insets(); rule.mainClock.advanceTimeBy(64)
      if (save) sc.onActivity { a ->
        val view = a.window.decorView; val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(a.window, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper()
        // A sheet or a question is a window of its own, over a dimmed screen.
        ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.let { w ->
          val v = w.decorView; val top = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
          PixelCopy.request(w, top, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper()
          Canvas(b).apply { drawColor(0x66000000); drawBitmap(top, (b.width - top.width) / 2f, (b.height - top.height) / 2f, null) }
        }
        File(dir, "$scene-${look.name}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT $scene-${look.name} ${b.width}x${b.height}")
      }
      rule.mainClock.autoAdvance = true
    }
  }
}
