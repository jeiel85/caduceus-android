package com.jeiel85.caduceus.ui.staff

import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Every number of one gesture (`assets/staff/poses.json`, shared with tools/staff/preview.py). */
class StaffPose(
  val power: Float, val orb: Float, val hold: Float,
  val coil: Float, val spread: Float, val loose: Float,
  val packets: Float, val gate: Float, val gateAt: Float,
  val wing: Float, val wingLight: Float,
  val scatter: Float, val veil: Float,
  /** Turns of phase a second (radians), the packets' speed, the wings' beat. */
  val turning: Float, val flowing: Float, val beat: Float,
) {
  companion object {
    @Volatile private var loaded: Map<String, StaffPose>? = null

    fun all(assets: AssetManager): Map<String, StaffPose> = loaded ?: parse(assets.open("staff/poses.json").bufferedReader().use { it.readText() }).also { loaded = it }

    fun parse(json: String): Map<String, StaffPose> {
      val o = JSONObject(json)
      return o.keys().asSequence().associateWith { name ->
        val p = o.getJSONObject(name)
        fun JSONArray.f(i: Int) = getDouble(i).toFloat()
        val l = p.getJSONArray("light"); val c = p.getJSONArray("coil"); val f = p.getJSONArray("flow")
        val w = p.getJSONArray("wing"); val g = p.getJSONArray("gone"); val t = p.getJSONArray("pace")
        StaffPose(l.f(0), l.f(1), l.f(3), c.f(0), c.f(1), c.f(2), f.f(0), f.f(1), f.f(2), w.f(0), w.f(1), g.f(0), g.f(1), t.f(0), t.f(1), t.f(2))
      }
    }
  }
}

/** One frame for the shader. Reused, not allocated, while drawing. */
class StaffFrame {
  var time = 0f
  var power = 0f; var orb = 0f; var lit = 1f; var breath = 0f
  var coil = .5f; var spread = .3f; var loose = .6f; var turn = .9f
  var flow = 0f; var packets = 0f; var gate = 0f; var gateAt = .9f
  var wing = 0f; var wingLight = 0f; var beat = 0f
  var scatter = 0f; var veil = 1f
  /** False: the next frame would look the same, so nothing more needs drawing. */
  var moving = true
}

/**
 * Moves the staff from gesture to gesture. No Android in it, so the motion itself is tested.
 * Waiting for the user is the only gesture that stands still: everything stops but one slow pulse.
 */
class StaffStage(private val poses: Map<String, StaffPose>) {
  val frame = StaffFrame()
  @Volatile var state = AgentState(Mood.UNKNOWN)
  /** The system's "remove animations" or battery saver: gestures change, nothing keeps moving. */
  @Volatile var calm = false

  private var shown: Mood? = null
  private var since = 0f
  private var busy = false
  private var jump = true
  private var turning = 0f; private var flowing = 0f; private var beating = 0f; private var phase = 0f
  private var easeIn = 0f

  private fun to(from: Float, target: Float, rate: Float, dt: Float): Float {
    if (jump) return target
    val next = from + (target - from) * (1 - exp(-dt * rate))
    if (abs(next - target) < .0006f) return target
    busy = true
    return next
  }

  /** As if it had been in [s] all along: opening a screen shows the state, not the way there. */
  fun settle(s: AgentState) { state = s; jump = true; step(0f) }

  fun step(dt: Float): StaffFrame {
    val s = state; val p = poses.getValue(s.mood.pose); val f = frame
    val first = jump
    if (shown != s.mood) { shown = s.mood; since = 0f; easeIn = 0f }
    busy = false
    since += dt; easeIn = (easeIn + dt * 1.8f).coerceAtMost(1f)
    // A reply closes the gate fast and opens it gently.
    val rate = if (s.mood == Mood.ASK) 7f else 3.2f * easeIn + .4f

    f.time = (f.time + dt) % 3600f
    f.power = to(f.power, p.power, rate, dt); f.orb = to(f.orb, p.orb, rate, dt)
    f.lit = to(f.lit, if (s.mood == Mood.LINK) s.lit else 1.1f, 2.6f, dt)
    f.coil = to(f.coil, p.coil, rate * .7f, dt); f.spread = to(f.spread, p.spread, rate * .7f, dt); f.loose = to(f.loose, p.loose, rate * .7f, dt)
    f.packets = to(f.packets, p.packets, rate, dt); f.gate = to(f.gate, p.gate, rate, dt); f.gateAt = p.gateAt.let { if (p.gate > 0f) it else f.gateAt }
    f.wing = to(f.wing, p.wing, rate * .8f, dt); f.wingLight = to(f.wingLight, p.wingLight, rate, dt)
    f.scatter = to(f.scatter, p.scatter, if (p.scatter > 0f) 1.6f else 4f, dt); f.veil = to(f.veil, p.veil, rate, dt)

    val still = calm || since > WINDS_DOWN && (s.mood == Mood.REST || s.mood == Mood.LOST || s.mood == Mood.UNKNOWN)
    turning = to(turning, if (still) 0f else p.turning, 1.4f, dt); flowing = to(flowing, if (still) 0f else p.flowing, 2.4f, dt); beating = to(beating, if (still) 0f else p.beat, 1.2f, dt)
    if (p.gate > 0f) {
      // The two streams swing the short way round to where they cross on the gate, and stay.
      val lock = lockTurn(f.coil, f.gateAt)
      val near = lock + ((f.turn - lock) / PI.toFloat()).roundToInt() * PI.toFloat()
      f.turn = to(f.turn, near, 6f, dt)
    } else f.turn = (f.turn + turning * dt) % (200 * PI.toFloat())
    f.flow = (f.flow + flowing * dt) % (200 * PI.toFloat())
    phase = (phase + dt) % 3600f
    f.beat = sin(phase * 1.3f) * .5f * beating
    val pulsing = s.mood == Mood.THINK || s.mood == Mood.ASK && since < WINDS_DOWN
    f.breath = if (calm || !pulsing && !busy) f.breath else .5f + .5f * sin(phase * if (s.mood == Mood.ASK) 2.1f else 1.7f)
    jump = false
    if (first) { turning = if (calm) 0f else p.turning; flowing = if (calm) 0f else p.flowing; beating = if (calm) 0f else p.beat }
    f.moving = busy || !calm && (abs(turning) > .001f || abs(flowing) > .001f || abs(beating) > .001f || pulsing)
    return f
  }

  companion object {
    /** Seconds after which a resting staff comes to a stop and the screen is no longer redrawn. */
    const val WINDS_DOWN = 18f
    /** The phase at which both streams cross the rod exactly [at] (units from the orb) for [coil] turns a unit. */
    fun lockTurn(coil: Float, at: Float): Float = -coil * (at + GATE_KNOT) * 2 * PI.toFloat()
    /** The knot sits this far under the gate line (see staff.frag). */
    const val GATE_KNOT = .07f
  }
}
