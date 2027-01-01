package com.jeiel85.caduceus.ui.staff

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import com.jeiel85.caduceus.BuildConfig

/**
 * The surface the staff is drawn on, on its own thread so text and buttons never wait for it. It is
 * transparent until its first frame, and when anything fails it says so once ([onFail]) and steps
 * back: the still picture under it stays, and nothing of the app depends on it.
 */
@SuppressLint("ViewConstructor")
internal class StaffView(
  context: Context, private val stage: StaffStage, private val onReady: () -> Unit, private val onFail: () -> Unit,
) : TextureView(context), TextureView.SurfaceTextureListener, Choreographer.FrameCallback {
  private val thread = HandlerThread("staff")
  private val handler: Handler
  private val density = resources.displayMetrics.density
  private val renderer = StaffRenderer(context.assets)
  private val latch = StaffLatch(context)
  private var display: EGLDisplay? = EGL14.EGL_NO_DISPLAY
  private var egl: EGLContext? = EGL14.EGL_NO_CONTEXT
  private var surface: EGLSurface? = EGL14.EGL_NO_SURFACE
  private var config: EGLConfig? = null
  private var w = 0; private var h = 0; private var dpW = 1f; private var dpH = 1f
  private var drawn = 0L; private var last = 0L; private var shown = false; private var broken = false; private var asleep = true; private var started = false
  @Volatile private var running = false
  @Volatile private var place: StaffPlace? = null
  @Volatile private var dark = true
  private val pace = StaffPace()

  init {
    isOpaque = false; alpha = 0f
    thread.start(); handler = Handler(thread.looper)
    surfaceTextureListener = this
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
  }

  fun play(on: Boolean) { running = on; if (on) wake() }
  fun set(place: StaffPlace, dark: Boolean) { if (this.place != place || this.dark != dark) { this.place = place; this.dark = dark; wake() } }

  /** What the staff shows changed: a staff that came to rest draws again. */
  fun wake() {
    safely {
      if (asleep && running && !broken && surface != EGL14.EGL_NO_SURFACE) { asleep = false; last = 0; Choreographer.getInstance().postFrameCallback(this) }
    }
  }

  private fun safely(what: () -> Unit): Boolean = handler.post { try { what() } catch (e: Throwable) { fail(e) } }

  fun release() { running = false; safely { drop(); destroy(); latch.done() }; thread.quitSafely() }

  override fun onSurfaceTextureAvailable(t: SurfaceTexture, width: Int, height: Int) = attach(t, width, height)
  override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, width: Int, height: Int) = attach(t, width, height)
  override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
  override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
    // The texture goes only after the GL thread let go of it.
    if (!safely { try { drop() } finally { t.release() } }) t.release()
    return false
  }

  private fun attach(t: SurfaceTexture, width: Int, height: Int) {
    safely {
      if (broken || width <= 0 || height <= 0) return@safely
      if (!shown) check(latch.tryOnce()) { "the app died drawing this last time" }
      val k = minOf(1f, 1200f / width) * pace.scale
      w = (width * k).toInt().coerceAtLeast(1); h = (height * k).toInt().coerceAtLeast(1)
      dpW = width / density; dpH = height / density
      drop()
      t.setDefaultBufferSize(w, h)
      if (egl == EGL14.EGL_NO_CONTEXT) create()
      surface = EGL14.eglCreateWindowSurface(display, config, t, intArrayOf(EGL14.EGL_NONE), 0)
      check(surface != EGL14.EGL_NO_SURFACE) { "surface ${EGL14.eglGetError()}" }
      check(EGL14.eglMakeCurrent(display, surface, surface, egl)) { "current ${EGL14.eglGetError()}" }
      if (!started) { renderer.start(); started = true }
      asleep = true
      paint(.016f) // not timed: it also makes the shader ready
      if (running) wake()
    }
  }

  private fun create() {
    display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1)) { "display" }
    val found = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
    EGL14.eglChooseConfig(
      display,
      intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_NONE),
      0, found, 0, 1, n, 0,
    )
    config = checkNotNull(found[0]) { "config" }
    egl = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
    check(egl != EGL14.EGL_NO_CONTEXT) { "context ${EGL14.eglGetError()}" }
  }

  override fun doFrame(nanos: Long) {
    if (!running || broken || place == null || surface == EGL14.EGL_NO_SURFACE) { asleep = true; return }
    // Slow light needs no 120 frames a second: 30 while it only drifts, 60 while it changes.
    val gap = if (stage.frame.packets > .4f || stage.frame.gate > .01f) 15_000_000L else 31_000_000L
    if (last != 0L && nanos - last < gap) { Choreographer.getInstance().postFrameCallback(this); return }
    val dt = if (last == 0L) 1 / 60f else ((nanos - last) / 1e9f).coerceIn(.001f, 1f)
    last = nanos
    try {
      val at = System.nanoTime(); val looking = pace.looking
      val more = paint(dt)
      if (pace.took(((if (looking) drawn else System.nanoTime()) - at) / 1e6f)) {
        Log.i(TAG, if (pace.still) "too slow here: one picture per gesture" else "drawing at ${(pace.scale * 100).toInt()}%")
        if (pace.still) stage.calm = true else post { surfaceTexture?.let { attach(it, width, height) } }
      }
      if (more && !pace.still) Choreographer.getInstance().postFrameCallback(this) else { asleep = true; if (pace.still && more) wake() }
    } catch (e: Throwable) { fail(e) }
  }

  private fun paint(dt: Float): Boolean {
    val place = place ?: return false
    var left = dt; var f = stage.step(minOf(left, .05f))
    while (left > .05f) { left -= .05f; f = stage.step(minOf(left, .05f)) }
    // Too slow to move: straight to the end of the gesture.
    if (pace.still) { stage.calm = true; var n = 0; while (f.moving && n++ < 400) f = stage.step(.05f) }
    renderer.draw(w, h, dpW, dpH, place, f, dark)
    if (pace.looking) GLES30.glFinish()
    drawn = System.nanoTime()
    if (!EGL14.eglSwapBuffers(display, surface)) {
      val e = EGL14.eglGetError()
      // The surface going first is not a failure.
      check(e == EGL14.EGL_BAD_SURFACE || e == EGL14.EGL_BAD_NATIVE_WINDOW || e == EGL14.EGL_SUCCESS) { "swap $e" }
      return false
    }
    if (!shown) {
      renderer.check("draw"); shown = true; latch.done()
      if (BuildConfig.DEBUG) Log.i(TAG, "first frame ${w}x$h")
      post { animate().alpha(1f).setDuration(260).withEndAction(onReady).start() }
    }
    return f.moving && !pace.still
  }

  private fun fail(e: Throwable) {
    if (broken) return
    broken = true
    Log.w(TAG, "the staff cannot be drawn on this device", e)
    runCatching { drop(); destroy() }
    latch.done()
    post { alpha = 0f; onFail() }
  }

  private fun drop() {
    if (surface == EGL14.EGL_NO_SURFACE) return
    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
    EGL14.eglDestroySurface(display, surface); surface = EGL14.EGL_NO_SURFACE; asleep = true
  }

  private fun destroy() {
    if (egl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, egl)
    if (display != EGL14.EGL_NO_DISPLAY) EGL14.eglReleaseThread()
    egl = EGL14.EGL_NO_CONTEXT; display = EGL14.EGL_NO_DISPLAY; started = false
  }

  private companion object { const val TAG = "Staff" }
}

/**
 * A graphics driver that takes the whole app down cannot be caught. So every try is counted on disk
 * before the first frame and the count wiped after it. Two in a row left standing mean the app dies
 * there, and the still picture is used for a week (one may just be the user closing the app right then).
 */
internal class StaffLatch(context: Context, private val build: String = "${BuildConfig.VERSION_CODE}/${android.os.Build.VERSION.INCREMENTAL}") {
  private val prefs = context.applicationContext.getSharedPreferences("staff", Context.MODE_PRIVATE)
  private var mine = false

  @SuppressLint("ApplySharedPref") // must be on disk before the driver gets its chance
  @Synchronized fun tryOnce(now: Long = System.currentTimeMillis()): Boolean {
    if (mine) return true
    val same = prefs.getString("build", null) == build && now - prefs.getLong("tried", 0) in 0..KEEP_MS
    val tries = if (same) prefs.getInt("tries", 0) else 0
    if (tries >= 2) return false
    prefs.edit().putString("build", build).putLong("tried", now).putInt("tries", tries + 1).commit()
    mine = true
    return true
  }

  @Synchronized fun done() { if (mine) { mine = false; prefs.edit().remove("tries").remove("tried").apply() } }

  companion object { const val KEEP_MS = 7 * 86_400_000L }
}
