package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.data.net.userVisible
import com.jeiel85.caduceus.data.net.parseStoredMessages
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.chat.ImagePrep
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Photos and voice messages in a chat (docs/DECISIONS.md D-018). */
@RunWith(RobolectricTestRunner::class)
class AttachmentsTest {
  @Test fun aBigPhotoIsDecodedAtAReducedSizeAndFitToTheLimit() {
    assertEquals(1, ImagePrep.sampleSize(1000, 800, 2048))
    assertEquals("halving 4000 would fall below 2048, so no reduction", 1, ImagePrep.sampleSize(4000, 3000, 2048))
    assertEquals("8000 can be halved once and still reach 2048", 2, ImagePrep.sampleSize(8000, 6000, 2048))
    assertEquals(4, ImagePrep.sampleSize(16000, 12000, 2048))
    assertEquals(2048 to 1536, ImagePrep.fit(4000, 3000, 2048))
    assertEquals("portrait: the long side is the height", 1536 to 2048, ImagePrep.fit(3000, 4000, 2048))
    assertEquals("a small photo is left alone", 640 to 480, ImagePrep.fit(640, 480, 2048))
    assertEquals("a thin strip keeps at least a pixel", 1 to 1024, ImagePrep.fit(1, 2000, 1024))
  }

  @Test fun theMarkerHermesStoresForAPhotoBecomesACamera() {
    assertEquals("📷 what is this?", userVisible("[User attached image: upload_1.jpg] what is this?", user = true))
    assertEquals("📷", userVisible("[User attached image: upload_1.jpg]", user = true).trim())
    assertEquals("the agent's own words are left as they are", "[User attached image: x]", userVisible("[User attached image: x]", user = false))
    val rows = JSONObject().put(
      "messages",
      JSONArray().put(JSONObject().put("id", 1).put("role", "user").put("content", "[User attached image: a.jpg]\nlook"))
        .put(JSONObject().put("id", 2).put("role", "assistant").put("content", "a cat")),
    ).toString()
    assertEquals(listOf("📷\nlook", "a cat"), parseStoredMessages(rows).map { it.text })
    assertEquals("📷\nlook", ChatViewModel.historyMessage(JSONObject().put("role", "user").put("text", "[User attached image: a.jpg]\nlook"))!!.text)
  }

  @Test fun aRecordingIsSentAsADataUrlAndTheWordsComeBack() {
    val server = MockWebServer()
    server.enqueue(MockResponse().addHeader("Content-Type", "application/json").setBody("""{"ok":true,"transcript":"  내일 회의 일정 알려줘 ","provider":"openai"}"""))
    server.start()
    try {
      val api = HermesApi(OkHttpClient(), server.url("/"), object : TokenSource {
        override fun token() = "t"
        override fun invalidate() = Unit
      })
      val words = api.transcribe(byteArrayOf(1, 2, 3, 4), "audio/mp4", "writer")
      assertEquals("내일 회의 일정 알려줘", words)
      val req = server.takeRequest()
      assertEquals("/api/audio/transcribe?profile=writer", req.path)
      val body = JSONObject(req.body.readUtf8())
      assertEquals("audio/mp4", body.getString("mime_type"))
      assertTrue(body.getString("data_url"), body.getString("data_url").startsWith("data:audio/mp4;base64,AQIDBA=="))
    } finally {
      server.shutdown()
    }
  }
}
