package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.ApiException
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.ui.chat.FilePrep
import com.jeiel85.caduceus.ui.chat.MediaRef
import com.jeiel85.caduceus.ui.chat.MediaRefs
import com.jeiel85.caduceus.ui.chat.SlashCommands
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Commands, files and the bot's pictures in a chat (docs/DECISIONS.md D-025). */
@RunWith(RobolectricTestRunner::class)
class ChatExtrasTest {
  @Test fun aSlashAndAWordIsACommandAPathIsNot() {
    assertEquals("model", SlashCommands.name("/model gpt-5"))
    assertEquals("new", SlashCommands.name("  /NEW  "))
    assertEquals("a skill's name may carry a colon", "plugin:review", SlashCommands.name("/plugin:review now"))
    assertNull(SlashCommands.name("hello /model"))
    assertNull(SlashCommands.name("/"))
    assertNull("a pasted path is words to send", SlashCommands.name("/home/me/notes.txt 읽어줘"))
    assertNull(SlashCommands.name("/ model"))
    assertEquals("gpt-5 fast", SlashCommands.argument("/model  gpt-5 fast "))
    assertEquals("", SlashCommands.argument("/usage"))
  }

  @Test fun commandsAreOfferedWhileTheNameIsTyped() {
    assertEquals(SlashCommands.all, SlashCommands.suggest("/"))
    assertEquals(listOf("stop", "status"), SlashCommands.suggest("/st").map { it.name })
    assertEquals(listOf("model"), SlashCommands.suggest("/MO").map { it.name })
    assertTrue("with an argument the choice is made", SlashCommands.suggest("/model gpt").isEmpty())
    assertTrue(SlashCommands.suggest("hello").isEmpty())
    assertTrue(SlashCommands.suggest("/nosuch").isEmpty())
  }

  @Test fun aFileGoesIntoThePromptAsTheReferenceHermesGave() {
    assertEquals("요약해줘", FilePrep.withRefs("요약해줘", emptyList()))
    assertEquals("요약해줘\n\n@file:uploads/a.pdf\n@file:uploads/b.csv", FilePrep.withRefs("요약해줘", listOf("@file:uploads/a.pdf", "@file:uploads/b.csv")))
  }

  @Test fun mediaMarkersLeaveTheWordsAndBecomeAttachments() {
    val (words, refs) = MediaRefs.split("Here is the chart.\n\nMEDIA:/home/hermes/.hermes/cache/chart.png\nMEDIA: \"/tmp/my report.pdf\"\nDone.")
    assertEquals("Here is the chart.\n\nDone.", words)
    assertEquals(listOf("/home/hermes/.hermes/cache/chart.png", "/tmp/my report.pdf"), refs.map { it.source })
    assertTrue(refs[0].image)
    assertFalse(refs[0].remote)
    assertEquals("chart.png", refs[0].name)
    assertFalse("a PDF is named, not drawn", refs[1].image)
    assertEquals("my report.pdf", refs[1].name)
  }

  @Test fun aMarkdownImageBecomesAnAttachmentToo() {
    val (words, refs) = MediaRefs.split("결과입니다 ![그래프](https://example.com/a/plot.PNG?v=2) 끝")
    assertEquals("결과입니다  끝", words)
    assertEquals(listOf(MediaRef("https://example.com/a/plot.PNG?v=2", "그래프")), refs)
    assertTrue(refs[0].remote)
    assertTrue("the type is read before the query", refs[0].image)
    assertEquals("plot.PNG", refs[0].name)
  }

  @Test fun whatIsShownAsCodeStaysCode() {
    val text = "Write it like this:\n```\nMEDIA:/tmp/x.png\n![a](b.png)\n```\nthen send."
    assertEquals(text to emptyList<MediaRef>(), MediaRefs.split(text))
  }

  @Test fun ordinaryTextIsUntouchedAndTheSameFileIsShownOnce() {
    val plain = "No media here.\n\n  indented line  \n"
    assertEquals(plain to emptyList<MediaRef>(), MediaRefs.split(plain))
    assertEquals(1, MediaRefs.split("MEDIA:/a/b.png\nMEDIA:/a/b.png").second.size)
    assertEquals("a sentence's full stop is not part of the path", "/a/b.png", MediaRefs.split("See MEDIA:/a/b.png.").second.single().source)
  }

  private fun api(server: MockWebServer) = HermesApi(OkHttpClient(), server.url("/"), object : TokenSource {
    override fun token() = "t"
    override fun invalidate() = Unit
  })

  @Test fun aPictureOnTheServerComesThroughTheDashboard() {
    val server = MockWebServer()
    server.enqueue(MockResponse().addHeader("Content-Type", "application/json").setBody("""{"data_url":"data:image/png;base64,AQIDBA=="}"""))
    server.enqueue(MockResponse().setResponseCode(403).addHeader("Content-Type", "application/json").setBody("""{"detail":"Path not allowed"}"""))
    server.enqueue(MockResponse().addHeader("Content-Type", "application/json").setBody("""{"data_url":""}"""))
    server.start()
    try {
      assertArrayEquals(byteArrayOf(1, 2, 3, 4), api(server).media("/home/hermes/.hermes/cache/my chart.png"))
      val req = server.takeRequest()
      assertEquals("/api/media?path=%2Fhome%2Fhermes%2F.hermes%2Fcache%2Fmy%20chart.png", req.path)
      assertEquals("Bearer t", req.getHeader("Authorization"))
      try { api(server).media("/etc/passwd"); fail("a refused path is an error") } catch (e: ApiException) { assertEquals(403, e.code) }
      try { api(server).media("/home/hermes/.hermes/cache/x.png"); fail("no picture is an error") } catch (_: ApiException) { }
    } finally {
      server.shutdown()
    }
  }

  @Test fun aSharedMessageStaysUnderTheBinderLimit() {
    assertEquals("short text goes whole", "hi", com.jeiel85.caduceus.ui.chat.ChatShare.capped("hi"))
    val long = "가".repeat(com.jeiel85.caduceus.ui.chat.ChatShare.MAX_CHARS + 10)
    val cut = com.jeiel85.caduceus.ui.chat.ChatShare.capped(long)
    assertTrue(cut.length <= com.jeiel85.caduceus.ui.chat.ChatShare.MAX_CHARS + 2)
    assertTrue(cut.endsWith("\n…"))
    // An emoji (two chars) straddling the cut is dropped whole, not split.
    val emoji = "a".repeat(com.jeiel85.caduceus.ui.chat.ChatShare.MAX_CHARS - 1) + "😀" + "tail"
    assertFalse(Character.isHighSurrogate(com.jeiel85.caduceus.ui.chat.ChatShare.capped(emoji).removeSuffix("\n…").last()))
  }

  @Test fun aServerPictureIsCachedUnderItsServer() {
    val local = MediaRef("images/a.png", "")
    assertTrue(com.jeiel85.caduceus.ui.chat.mediaKey("s1", local) != com.jeiel85.caduceus.ui.chat.mediaKey("s2", local))
    val web = MediaRef("https://example.com/a.png", "")
    assertEquals("a web picture is the same everywhere", com.jeiel85.caduceus.ui.chat.mediaKey("s1", web), com.jeiel85.caduceus.ui.chat.mediaKey("s2", web))
  }
}
