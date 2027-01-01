package com.jeiel85.caduceus.screens

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Every scene of [Scenes] can be drawn. With `-Pshots=…` the chosen ones are saved as pictures (see [Shots]). */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest(private val scene: String, private val look: String) {
  @get:Rule val rule = createEmptyComposeRule()

  @Test fun isDrawn() {
    val l = Shots.LOOKS.first { it.name == look }
    Shots.draw(rule, scene, l, save = Shots.asked.isNotEmpty()) { Scenes(l.lang == "ko").Show(scene) }
  }

  companion object {
    @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
    fun all(): List<Array<Any>> {
      val looks = System.getProperty("looks").orEmpty().split(',').filter { it.isNotBlank() }.ifEmpty { listOf(if (Shots.asked.isEmpty()) "bigday" else "night") }
      val names = Scenes(true).names.filter { n -> Shots.asked.isEmpty() || Shots.asked.any { it == "all" || n == it || it.endsWith("*") && n.startsWith(it.dropLast(1)) } }
      return names.flatMap { n -> looks.map { arrayOf<Any>(n, it) } }
    }
  }
}
