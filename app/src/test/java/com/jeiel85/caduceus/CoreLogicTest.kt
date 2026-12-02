package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.store.ServerStore
import com.jeiel85.caduceus.ui.chat.MarkdownParser
import com.jeiel85.caduceus.ui.chat.MdBlock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CoreLogicTest {
  @Test fun markdownBlocks() {
    val md = """
      # Title
      Some **bold** text
      continues here.

      - one
      - two
      1. first
      ```kotlin
      val x = 1
      ```
      > quoted
    """.trimIndent()
    val blocks = MarkdownParser.parse(md)
    assertEquals(MdBlock.Heading(1, "Title"), blocks[0])
    assertEquals(MdBlock.Paragraph("Some **bold** text\ncontinues here."), blocks[1])
    assertEquals(MdBlock.Bullet(listOf("one", "two"), ordered = false), blocks[2])
    assertEquals(MdBlock.Bullet(listOf("first"), ordered = true), blocks[3])
    assertEquals(MdBlock.Code("kotlin", "val x = 1"), blocks[4])
    assertEquals(MdBlock.Quote("quoted"), blocks[5])
  }

  @Test fun unterminatedCodeFenceKeepsContent() {
    val blocks = MarkdownParser.parse("```\nstreaming…")
    assertEquals(listOf(MdBlock.Code("", "streaming…")), blocks)
  }

  @Test fun bareLinksEndWhereTheAddressDoes() {
    assertEquals("https://a.example/x", MarkdownParser.bareUrl("https://a.example/x을"))
    assertEquals("https://a.example/x", MarkdownParser.bareUrl("https://a.example/x."))
    assertEquals("https://a.example/x?q=1", MarkdownParser.bareUrl("https://a.example/x?q=1,"))
    assertEquals("https://a.example/a.b", MarkdownParser.bareUrl("https://a.example/a.b"))
  }

  @Test fun originNormalization() {
    assertEquals("https://host.ts.net:9443/", Connection.normalizeOrigin("host.ts.net:9443")?.toString())
    assertEquals("http://100.1.2.3:9119/", Connection.normalizeOrigin(" http://100.1.2.3:9119/login?x=1 ")?.toString())
    assertNull(Connection.normalizeOrigin(""))
    assertNull(Connection.normalizeOrigin("http://"))
  }

  @Test fun privateHosts() {
    assertTrue(Connection.isPrivateHost("100.112.195.1"))
    assertTrue(Connection.isPrivateHost("192.168.0.4"))
    assertTrue(Connection.isPrivateHost("hermes-a1.tail371009.ts.net"))
    assertTrue(Connection.isPrivateHost("127.0.0.1"))
    assertFalse(Connection.isPrivateHost("100.200.1.1"))
    assertFalse(Connection.isPrivateHost("8.8.8.8"))
    assertFalse(Connection.isPrivateHost("example.com"))
    assertFalse("a public name that starts like a private address", Connection.isPrivateHost("10.0.0.1.example.com"))
    assertFalse(Connection.isPrivateHost("192.168.0.4.nip.io"))
    assertFalse(Connection.isPrivateHost("10.0.0.999"))
  }

  @Test fun serverRoundTripKeepsSshSettings() {
    val servers = listOf(
      ServerConfig(id = "a", name = "A", baseUrl = "https://a/", username = "u"),
      ServerConfig(
        id = "b", name = "B", baseUrl = "", username = "v",
        ssh = SshConfig("h", 2222, "root", SshAuth.PRIVATE_KEY, "127.0.0.1", 9120, "SHA256:abc"),
      ),
    )
    assertEquals(servers, ServerStore.decode(ServerStore.encode(servers)))
  }

  @Test fun socketRoutesFrames() = runTest {
    val s = HermesSocket(OkHttpClient())
    val ev = backgroundScope.launch { }
    val events = mutableListOf<String>()
    val job = launch { s.events.collect { events += it.type + "@" + it.sessionId } }
    val reqJob = launch { val r = s.requests.first(); events += "req:" + r.method + ":" + r.id }
    testScheduler.runCurrent()
    s.dispatch("""{"jsonrpc":"2.0","method":"event","params":{"type":"message.delta","session_id":"s1","payload":{"text":"hi"}}}""")
    s.dispatch("""{"jsonrpc":"2.0","id":"srq-1","method":"approval","params":{"command":"rm -rf x"}}""")
    s.dispatch("not json")
    testScheduler.runCurrent()
    assertEquals(listOf("message.delta@s1", "req:approval:srq-1"), events)
    job.cancel(); reqJob.cancel(); ev.cancel()
  }
}
