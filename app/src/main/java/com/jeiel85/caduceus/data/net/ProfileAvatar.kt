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
}
