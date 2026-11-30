package com.jeiel85.caduceus.ui.chat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Records a voice message for Hermes to turn into text (`POST /api/audio/transcribe`, docs/DECISIONS.md
 * D-018): AAC in an MP4 container, mono, 16 kHz, which Hermes takes as `audio/mp4`. The file lives in
 * the app's cache only until it is read and is deleted by [stop] and [cancel].
 */
class VoiceRecorder(private val context: Context) {
  private var recorder: MediaRecorder? = null
  private var file: File? = null
  private var startedAt = 0L

  val recording: Boolean get() = recorder != null

  /** False when the microphone is busy or recording cannot start. */
  fun start(): Boolean {
    if (recorder != null) return true
    val out = File.createTempFile("voice-", ".m4a", context.cacheDir)
    @Suppress("DEPRECATION")
    val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
    return try {
      r.setAudioSource(MediaRecorder.AudioSource.MIC)
      r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
      r.setAudioChannels(1)
      r.setAudioSamplingRate(SAMPLE_RATE)
      r.setAudioEncodingBitRate(BIT_RATE)
      r.setMaxDuration(MAX_MS)
      r.setOutputFile(out.absolutePath)
      r.prepare()
      r.start()
      recorder = r
      file = out
      startedAt = System.currentTimeMillis()
      true
    } catch (e: Exception) {
      runCatching { r.release() }
      out.delete()
      false
    }
  }

  /** Ends the recording and returns its bytes; null when it was too short to hold speech or failed. */
  fun stop(): ByteArray? {
    val r = recorder ?: return null
    val f = file
    val tooShort = System.currentTimeMillis() - startedAt < MIN_MS
    recorder = null
    file = null
    // stop() throws when nothing was captured yet.
    val stopped = runCatching { r.stop() }.isSuccess
    runCatching { r.release() }
    val bytes = if (stopped && !tooShort && f != null) runCatching { f.readBytes() }.getOrNull() else null
    f?.delete()
    return bytes?.takeIf { it.isNotEmpty() }
  }

  fun cancel() {
    stop()
  }

  companion object {
    const val MIME = "audio/mp4"
    private const val SAMPLE_RATE = 16_000
    private const val BIT_RATE = 32_000
    private const val MIN_MS = 600L
    private const val MAX_MS = 5 * 60_000
  }
}
