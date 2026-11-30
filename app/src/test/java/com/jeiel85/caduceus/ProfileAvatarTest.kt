package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.ProfileAvatar
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfileAvatarTest {
  private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01)
  private fun reply(found: Boolean, data: String) = JSONObject().put("found", found).put("data", data)

  @Test fun decodesDataUrl() {
    val b64 = java.util.Base64.getEncoder().encodeToString(jpeg)
    assertArrayEquals(jpeg, ProfileAvatar.bytes(reply(true, "data:image/jpeg;base64,$b64")))
  }

  @Test fun noAvatar() {
    assertNull(ProfileAvatar.bytes(JSONObject().put("found", false)))
  }

  @Test fun rejectsOtherTypesAndBadBase64() {
    assertNull(ProfileAvatar.bytes(reply(true, "data:text/html;base64,PGI+")))
    assertNull(ProfileAvatar.bytes(reply(true, "data:image/png;base64,***")))
    assertNull(ProfileAvatar.bytes(reply(true, "")))
  }
}
