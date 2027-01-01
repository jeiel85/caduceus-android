package com.jeiel85.caduceus.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.jeiel85.caduceus.ui.theme.DayLume
import com.jeiel85.caduceus.ui.theme.Lume
import com.jeiel85.caduceus.ui.theme.NightLume
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every colour that words are written in, on every ground they are written on: at least 4.5:1 (WCAG AA). */
class ContrastTest {
  private fun ratio(a: Color, b: Color): Float { val x = a.luminance(); val y = b.luminance(); return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f) }

  private fun check(name: String, c: Lume) {
    val grounds = mapOf("ground" to c.ground, "raised" to c.raised, "sunk" to c.sunk, "high" to c.high)
    val washes = mapOf("youWash" to c.youWash, "agentWash" to c.agentWash, "rodWash" to c.rodWash, "gateWash" to c.gateWash, "badWash" to c.badWash)
    val low = buildList {
      fun on(word: String, ink: Color, where: String, ground: Color) { val r = ratio(ink, ground); if (r < 4.5f) add("$name $word on $where: %.2f".format(r)) }
      (grounds + washes).forEach { (w, g) -> on("ink", c.ink, w, g); on("soft", c.soft, w, g) }
      grounds.filterKeys { it != "high" }.forEach { (w, g) -> on("faint", c.faint, w, g); on("you", c.you, w, g); on("agent", c.agent, w, g); on("rod", c.rod, w, g); on("gate", c.gate, w, g); on("bad", c.bad, w, g) }
      on("you", c.you, "youWash", c.youWash); on("agent", c.agent, "agentWash", c.agentWash); on("rod", c.rod, "rodWash", c.rodWash); on("gate", c.gate, "gateWash", c.gateWash); on("bad", c.bad, "badWash", c.badWash)
      on("onYou", c.onYou, "you", c.you); on("onGate", c.onGate, "gate", c.gate)
    }
    assertTrue(low.joinToString("\n"), low.isEmpty())
  }

  @Test fun night() = check("night", NightLume)
  @Test fun day() = check("day", DayLume)
}
