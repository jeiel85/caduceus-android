package com.jeiel85.caduceus.ui.chat

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream

/** A photo ready to send: [jpeg] for Hermes, [thumb] for the bubble that shows it. */
class PreparedImage(val jpeg: ByteArray, val thumb: ByteArray)

/**
 * Photos the user attaches (docs/DECISIONS.md D-018). Hermes takes at most 25 MB per image
 * (`image.attach_bytes`, tui_gateway/prompt_attachments.py) and a vision model needs far less, so a
 * photo is turned upright, scaled to [MAX_EDGE] pixels on its long side and sent as a JPEG.
 */
object ImagePrep {
  const val MAX_EDGE = 2048
  const val THUMB_EDGE = 320
  private const val QUALITY = 85
  private const val THUMB_QUALITY = 70
  /** How many photos one message carries. */
  const val MAX_PHOTOS = 4

  /** The power-of-two decode step that keeps the result at least [target] pixels on its long side. */
  internal fun sampleSize(width: Int, height: Int, target: Int): Int {
    var s = 1
    val long = maxOf(width, height)
    while (long / (s * 2) >= target) s *= 2
    return s
  }

  /** [width]x[height] scaled down to [maxEdge] on the long side, never up. */
  internal fun fit(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
    val long = maxOf(width, height)
    if (long <= maxEdge || long <= 0) return width to height
    return maxOf(1, (width.toLong() * maxEdge / long).toInt()) to maxOf(1, (height.toLong() * maxEdge / long).toInt())
  }

  /** Blocking; null when the file is not a readable image. */
  fun prepare(resolver: ContentResolver, uri: Uri): PreparedImage? {
    val bitmap = decode(resolver, uri, MAX_EDGE) ?: return null
    val jpeg = jpeg(bitmap, QUALITY)
    val (tw, th) = fit(bitmap.width, bitmap.height, THUMB_EDGE)
    val thumb = Bitmap.createScaledBitmap(bitmap, tw, th, true)
    return PreparedImage(jpeg, jpeg(thumb, THUMB_QUALITY))
  }

  /** Edge of a bot's profile picture: Telegram shows them at 640 px at most. */
  const val AVATAR_EDGE = 640

  /**
   * Blocking: [uri] as a square JPEG profile picture (the centre of the photo, at most [AVATAR_EDGE] px),
   * or null when the file is not a readable image.
   */
  fun avatar(resolver: ContentResolver, uri: Uri): ByteArray? {
    val src = decode(resolver, uri, AVATAR_EDGE * 2) ?: return null
    val side = minOf(src.width, src.height)
    val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
    val edge = minOf(side, AVATAR_EDGE)
    return jpeg(if (edge == side) square else Bitmap.createScaledBitmap(square, edge, edge, true), QUALITY)
  }

  /** A small preview of [uri] for the attachment chip; null when it cannot be read. */
  fun thumbnail(resolver: ContentResolver, uri: Uri): Bitmap? = decode(resolver, uri, THUMB_EDGE)

  private fun decode(resolver: ContentResolver, uri: Uri, edge: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, edge) }
    val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
    val upright = rotate(raw, orientation(resolver, uri))
    val (w, h) = fit(upright.width, upright.height, edge)
    val scaled = if (w == upright.width && h == upright.height) upright else Bitmap.createScaledBitmap(upright, w, h, true)
    // A transparent PNG would turn black as a JPEG.
    if (!scaled.hasAlpha()) scaled else Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888).also {
      Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(scaled, 0f, 0f, null) }
    }
  }.getOrNull()

  private fun orientation(resolver: ContentResolver, uri: Uri): Int = runCatching {
    resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
  }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

  private fun rotate(src: Bitmap, orientation: Int): Bitmap {
    val m = Matrix()
    when (orientation) {
      ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
      ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
      ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
      ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
      ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
      else -> return src
    }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
  }

  private fun jpeg(bitmap: Bitmap, quality: Int): ByteArray =
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
}
