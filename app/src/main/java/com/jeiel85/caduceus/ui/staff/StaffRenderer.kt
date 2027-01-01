package com.jeiel85.caduceus.ui.staff

import android.content.res.AssetManager
import android.opengl.GLES30.*
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Where the staff stands in its view, all in dp. */
data class StaffPlace(val x: Float, val orb: Float, val foot: Float, val unit: Float, val fadeFrom: Float, val fadeTo: Float)

/** Draws `assets/staff/staff.frag`. Lives on the GL thread; any failure is an exception for [StaffView] to give up on. */
internal class StaffRenderer(private val assets: AssetManager) {
  private var program = 0
  private val at = HashMap<String, Int>()
  private val inks = JSONObject(text("inks.json"))

  private fun text(name: String) = assets.open("staff/$name").bufferedReader().use { it.readText() }
  private fun loc(n: String) = at.getOrPut(n) { glGetUniformLocation(program, n) }

  fun start() {
    at.clear()
    program = glCreateProgram()
    for ((name, kind) in listOf("staff.vert" to GL_VERTEX_SHADER, "staff.frag" to GL_FRAGMENT_SHADER)) {
      val s = glCreateShader(kind); glShaderSource(s, text(name)); glCompileShader(s)
      val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0); check(ok[0] != 0) { "$name ${glGetShaderInfoLog(s)}" }
      glAttachShader(program, s); glDeleteShader(s)
    }
    glLinkProgram(program)
    val ok = IntArray(1); glGetProgramiv(program, GL_LINK_STATUS, ok, 0); check(ok[0] != 0) { "link ${glGetProgramInfoLog(program)}" }
    val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).apply { position(0) }
    val id = IntArray(1); glGenBuffers(1, id, 0); glBindBuffer(GL_ARRAY_BUFFER, id[0]); glBufferData(GL_ARRAY_BUFFER, 32, quad, GL_STATIC_DRAW)
    glEnableVertexAttribArray(0); glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0)
    glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND)
  }

  /** [w] [h] in pixels, [dpW] [dpH] the same area in dp. */
  fun draw(w: Int, h: Int, dpW: Float, dpH: Float, place: StaffPlace, f: StaffFrame, dark: Boolean) {
    glViewport(0, 0, w, h); glUseProgram(program)
    glUniform2f(loc("uSize"), dpW, dpH)
    glUniform4f(loc("uRod"), place.x, place.orb, place.foot, place.unit)
    glUniform2f(loc("uFade"), place.fadeFrom, place.fadeTo)
    glUniform1f(loc("uTime"), f.time); glUniform1f(loc("uDay"), if (dark) 0f else 1f)
    val ink = inks.getJSONObject(if (dark) "night" else "day")
    for ((u, k) in INKS) { val c = ink.getString(k).toInt(16); glUniform3f(loc(u), (c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f) }
    val think = if (f.orb > .8f) .75f + .35f * f.breath else 1f
    glUniform4f(loc("uLight"), f.power, f.orb * think, f.lit, f.breath)
    glUniform4f(loc("uCoil"), f.coil, f.spread, f.loose, f.turn)
    glUniform4f(loc("uFlow"), f.flow, f.packets, f.gate, f.gateAt)
    glUniform3f(loc("uWing"), f.wing, f.wingLight, f.beat)
    glUniform2f(loc("uGone"), f.scatter, f.veil)
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
  }

  fun check(where: String) { val e = glGetError(); check(e == GL_NO_ERROR) { "$where GL $e" } }

  private companion object {
    val INKS = listOf("uGround" to "ground", "uHaze" to "haze", "uRodInk" to "rod", "uYou" to "you", "uAgent" to "agent", "uGateInk" to "gate")
  }
}
