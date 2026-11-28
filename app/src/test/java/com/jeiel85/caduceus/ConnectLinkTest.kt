package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.ConnectLink
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConnectLinkTest {
  // Produced by `tools/caduceus-link.py` — the app must keep reading what the generators write.
  private val fromScriptUrl = "caduceus://connect?d=eyJ2IjoxLCJuIjoiTXkgSGVybWVzIiwidSI6Imh0dHBzOi8vaG9zdC50YWlsbmV0LnRzLm5ldDo5NDQzIiwibCI6ImRlbW8ifQ"
  private val fromScriptSsh = "caduceus://connect?d=eyJ2IjoxLCJuIjoiQTEiLCJ1IjoiIiwibCI6ImRlbW8iLCJzIjp7ImgiOiJoZXJtZXMtYTEiLCJvIjoyMjAwLCJsIjoidWJ1bnR1IiwiciI6IjEyNy4wLjAuMSIsInEiOjkxMTl9fQ"

  @Test fun readsScriptUrlLink() {
    assertEquals(ConnectLink("My Hermes", "https://host.tailnet.ts.net:9443", "demo", null, null), ConnectLink.parse(fromScriptUrl))
  }

  @Test fun readsScriptSshLink() {
    val l = ConnectLink.parse(fromScriptSsh)!!
    assertEquals(SshConfig("hermes-a1", 2200, "ubuntu", SshAuth.PASSWORD, "127.0.0.1", 9119), l.ssh)
    assertEquals("demo", l.username)
  }

  @Test fun bareCodeAndLandingLinkWork() {
    val code = fromScriptUrl.substringAfter("d=")
    assertEquals("demo", ConnectLink.parse(code)?.username)
    assertEquals("demo", ConnectLink.parse("https://jeiel85.github.io/caduceus-android/connect.html#d=$code")?.username)
  }

  @Test fun roundTripWithPassword() {
    val l = ConnectLink("한글 서버", "https://x:1", "u", "p@ss", null)
    assertEquals(l, ConnectLink.parse(l.toUri()))
  }

  @Test fun rejectsGarbage() {
    assertNull(ConnectLink.parse("hello"))
    assertNull(ConnectLink.parse("caduceus://connect?d=!!!"))
    assertNull(ConnectLink.parse(""))
  }
}
