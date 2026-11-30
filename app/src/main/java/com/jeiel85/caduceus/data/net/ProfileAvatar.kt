package com.jeiel85.caduceus.data.net

import org.json.JSONObject

/**
 * A profile's avatar as the gateway's `profiles.get_asset` returns it (Hermes v0.23.4,
 * `tui_gateway/methods_profiles.py`): `{"found": true, "mime": "image/jpeg", "data": "data:image/jpeg;base64,…"}`,
 * or `{"found": false}`. The file is `<profile>/assets/avatar.{png,jpg,webp}`; hermes-setting's
 * `setup-bot-names.sh` fills it with the bot's Telegram profile picture.
 */
object ProfileAvatar {
  private val DATA_URL = Regex("^data:image/(?:png|jpeg|webp);base64,(.+)$", RegexOption.DOT_MATCHES_ALL)

  /** The image bytes, or null when there is no avatar or the reply is not an image data URL. */
  fun bytes(result: JSONObject): ByteArray? {
    if (!result.optBoolean("found")) return null
    val b64 = DATA_URL.find(result.optString("data"))?.groupValues?.get(1) ?: return null
    return runCatching { java.util.Base64.getMimeDecoder().decode(b64) }.getOrNull()?.takeIf { it.isNotEmpty() }
  }

  /** The power-of-two decode step that keeps the long side at least [edge] pixels. */
  internal fun sampleSize(width: Int, height: Int, edge: Int): Int {
    var s = 1
    while (maxOf(width, height) / (s * 2) >= edge) s *= 2
    return s
  }

  /**
   * [bytes] decoded for an avatar of at most a few dozen dp: sampled down so the long side stays near [edge]
   * pixels (a 2 MB picture set elsewhere may be 4096 px wide), or null when it is not a readable image.
   */
  fun decode(bytes: ByteArray, edge: Int = 256): android.graphics.Bitmap? = runCatching {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, edge) }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
  }.getOrNull()

  /** `profiles.set_asset` params that store [jpeg] as [profile]'s avatar, or remove it when [jpeg] is null. */
  fun setParams(profile: String, jpeg: ByteArray?): JSONObject {
    val p = JSONObject().put("name", profile).put("asset", "avatar")
    return if (jpeg == null) p.put("clear", true)
    else p.put("data", "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(jpeg))
  }
}
