package com.jeiel85.caduceus

import android.content.Context
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.net.ProxyHeaders
import com.jeiel85.caduceus.data.net.ServerRequest
import com.jeiel85.caduceus.data.net.isSupportedVersion
import com.jeiel85.caduceus.data.net.parseSessions
import com.jeiel85.caduceus.data.net.parseVersion
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.data.store.SecretBox
import com.jeiel85.caduceus.data.store.ServerStore
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Token sign-in, proxy headers and diagnostics, key loss, paging, backoff and clarify (v0.2). */
@RunWith(RobolectricTestRunner::class)
class RefinementTest {
  private lateinit var server: MockWebServer
  /** What the fake server does for `/api/status` and gated routes. */
  private var statusResponse: () -> MockResponse = { json("""{"version":"0.23.4","gateway_running":true}""") }
  private var requireHeader: Pair<String, String>? = null
  private val seen = mutableListOf<RecordedRequest>()

  private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).addHeader("Content-Type", "application/json").setBody(body)

  @Before fun setUp() {
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        seen += request
        requireHeader?.let { (k, v) ->
          if (request.getHeader(k) != v) return MockResponse().setResponseCode(403).addHeader("Content-Type", "text/html").setBody("<html>Forbidden by proxy</html>")
        }
        return when (request.requestUrl!!.encodedPath) {
          "/api/status" -> statusResponse()
          "/api/auth/providers" -> json("""{"providers":[{"name":"session-token","supports_password":false}]}""")
          "/api/profiles" ->
            if (request.getHeader("Authorization") == "Bearer good-token") json("""{"profiles":[]}""")
            else json("""{"detail":"Not authenticated"}""", 401)
          else -> json("{}", 404)
        }
      }
    }
    server.start()
  }

  @After fun tearDown() = server.shutdown()

  private object PlainBox : SecretBox {
    override fun seal(plain: String) = "p:$plain"
    override fun open(sealed: String) = sealed.removePrefix("p:")
  }

  /** A Keystore whose key was wiped: everything saved before is unreadable. */
  private object LostKeyBox : SecretBox {
    override fun seal(plain: String) = "p:$plain"
    override fun open(sealed: String): String? = null
  }

  private fun store(box: SecretBox = PlainBox, name: String = "t" + System.nanoTime()) =
    ServerStore(RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE), box)

  private fun tokenServer() = ServerConfig(id = "s", name = "S", baseUrl = server.url("/").toString(), username = "", auth = AuthKind.TOKEN)

  @Test fun tokenSignInSendsBearerAndProxyHeaders() = runBlocking {
    requireHeader = "CF-Access-Client-Id" to "abc"
    val st = store()
    val srv = tokenServer().also(st::upsert)
    st.putExtraHeaders(srv.id, mapOf("CF-Access-Client-Id" to "abc"))
    val c = Connection(OkHttpClient(), st)
    c.connect(srv, "good-token")
    assertTrue(c.state.value.toString(), c.state.value is LinkState.Online)
    assertEquals("good-token", st.secret(srv.id, Secret.SESSION_TOKEN))
    assertTrue(seen.all { it.getHeader("CF-Access-Client-Id") == "abc" })
  }

  @Test fun proxyHeadersDoNotFollowRedirectsToAnotherOrigin() = runBlocking {
    val other = MockWebServer().apply {
      enqueue(MockResponse().addHeader("Content-Type", "text/html").setBody("<html>sign in</html>"))
      start()
    }
    statusResponse = { MockResponse().setResponseCode(302).addHeader("Location", other.url("/login").toString()) }
    val st = store()
    val srv = tokenServer().also(st::upsert)
    st.putExtraHeaders(srv.id, mapOf("CF-Access-Client-Secret" to "s3cret"))
    val c = Connection(OkHttpClient(), st)
    c.connect(srv, "good-token")
    assertEquals("proxy_auth", (c.state.value as LinkState.Failed).code)
    assertEquals("s3cret", seen.first().getHeader("CF-Access-Client-Secret"))
    assertNull("secret leaked across the redirect", other.takeRequest().getHeader("CF-Access-Client-Secret"))
    other.shutdown()
  }

  @Test fun websocketUpgradeCarriesProxyHeaders() = runBlocking {
    val ws = MockWebServer().apply {
      dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
          if (request.getHeader("CF-Access-Client-Id") != "abc") MockResponse().setResponseCode(403).setBody("<html>proxy</html>")
          else MockResponse().withWebSocketUpgrade(object : okhttp3.WebSocketListener() {
            override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) {
              webSocket.send("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","session_id":"","payload":{}}}""")
            }
            override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
          })
      }
      start()
    }
    val withHeaders = com.jeiel85.caduceus.data.net.HermesSocket(OkHttpClient())
    withHeaders.connect(ws.url("/"), "token" to "t", mapOf("CF-Access-Client-Id" to "abc"))
    assertEquals(com.jeiel85.caduceus.data.net.HermesSocket.State.READY, withHeaders.state.value)
    withHeaders.close()
    val without = com.jeiel85.caduceus.data.net.HermesSocket(OkHttpClient())
    val refused = runCatching { without.connect(ws.url("/"), "token" to "t") }.exceptionOrNull()
    assertEquals(403, (refused as com.jeiel85.caduceus.data.net.UpgradeRefused).httpCode)
    ws.shutdown()
  }

  @Test fun wrongTokenAsksToSignInAgain() = runBlocking {
    val st = store()
    val c = Connection(OkHttpClient(), st)
    c.connect(tokenServer().also(st::upsert), "bad")
    val f = c.state.value as LinkState.Failed
    assertEquals("auth_bad_token", f.code)
    assertTrue(f.needsSignIn)
  }

  @Test fun passwordModeOnTokenOnlyDashboardSuggestsToken() = runBlocking {
    val st = store()
    val srv = tokenServer().copy(auth = AuthKind.PASSWORD, username = "u").also(st::upsert)
    val c = Connection(OkHttpClient(), st)
    c.connect(srv, "pw")
    assertEquals("auth_use_token", (c.state.value as LinkState.Failed).code)
  }

  @Test fun proxyRefusalIsTold() = runBlocking {
    requireHeader = "CF-Access-Client-Id" to "abc"
    val st = store()
    val c = Connection(OkHttpClient(), st)
    c.connect(tokenServer().also(st::upsert), "good-token")
    val f = c.state.value as LinkState.Failed
    assertEquals("proxy_auth", f.code)
    assertEquals("403", f.detail)
  }

  @Test fun otherWebServerIsNotHermes() = runBlocking {
    statusResponse = { MockResponse().addHeader("Content-Type", "text/html").setBody("<html>router admin</html>") }
    val st = store()
    val c = Connection(OkHttpClient(), st)
    c.connect(tokenServer().also(st::upsert), "good-token")
    assertEquals("not_hermes", (c.state.value as LinkState.Failed).code)
  }

  @Test fun oldHermesIsTold() = runBlocking {
    statusResponse = { json("""{"version":"0.22.9"}""") }
    val st = store()
    val c = Connection(OkHttpClient(), st)
    c.connect(tokenServer().also(st::upsert), "good-token")
    val f = c.state.value as LinkState.Failed
    assertEquals("old_version", f.code)
    assertEquals("0.22.9", f.detail)
  }

  @Test fun lostKeystoreKeyAsksForSignIn() = runBlocking {
    val name = "lost" + System.nanoTime()
    val before = store(PlainBox, name)
    val srv = tokenServer().also(before::upsert)
    before.putSecret(srv.id, Secret.SESSION_TOKEN, "good-token")
    val after = store(LostKeyBox, name)
    assertEquals(listOf(Secret.SESSION_TOKEN), after.unreadableSecrets(srv.id))
    val c = Connection(OkHttpClient(), after)
    c.connect(srv)
    val f = c.state.value as LinkState.Failed
    assertEquals("auth_key_lost", f.code)
    assertTrue(f.needsSignIn)
    assertTrue("unreadable secrets are dropped", after.unreadableSecrets(srv.id).isEmpty())
  }

  /** A Keystore that fails for now (e.g. "system error") but still has the key. */
  private object TransientBox : SecretBox {
    override fun seal(plain: String) = "p:$plain"
    override fun open(sealed: String): String? = null
    override fun isLost(sealed: String) = false
  }

  @Test fun transientKeystoreErrorKeepsSecrets() {
    val name = "transient" + System.nanoTime()
    val before = store(PlainBox, name)
    before.putSecret("s", Secret.SSH_PRIVATE_KEY, "key")
    val after = store(TransientBox, name)
    assertTrue(after.unreadableSecrets("s").isEmpty())
    assertEquals("key", store(PlainBox, name).secret("s", Secret.SSH_PRIVATE_KEY))
  }

  @Test fun retypedPasswordDoesNotHideLostSshKey() = runBlocking {
    val name = "lostssh" + System.nanoTime()
    val before = store(PlainBox, name)
    val srv = tokenServer().also(before::upsert)
    before.putSecret(srv.id, Secret.SESSION_TOKEN, "good-token")
    before.putSecret(srv.id, Secret.SSH_PASSWORD, "ssh-pw")
    val after = store(LostKeyBox, name)
    val c = Connection(OkHttpClient(), after)
    c.connect(srv, "good-token")
    assertEquals("auth_key_lost", (c.state.value as LinkState.Failed).code)
  }

  @Test fun onlyClientErrorsStopReconnecting() {
    val final = listOf(400, 401, 403, 404, 426).map { com.jeiel85.caduceus.data.net.UpgradeRefused(it).isFinal }
    val retried = listOf(408, 429, 500, 502, 503, 504).map { com.jeiel85.caduceus.data.net.UpgradeRefused(it).isFinal }
    assertTrue(final.all { it })
    assertTrue(retried.none { it })
  }

  @Test fun replyLeftStreamingIsClosedAfterReconnect() {
    fun msg(key: String, role: com.jeiel85.caduceus.data.model.Role, text: String, streaming: Boolean = false, tools: List<com.jeiel85.caduceus.data.model.ToolCall> = emptyList()) =
      com.jeiel85.caduceus.data.model.ChatMessage(key, role, text, streaming = streaming, tools = tools)
    val user = com.jeiel85.caduceus.data.model.Role.USER
    val bot = com.jeiel85.caduceus.data.model.Role.ASSISTANT
    val tool = com.jeiel85.caduceus.data.model.ToolCall("t1", "terminal", "ls", done = false)
    val cut = listOf(msg("u", user, "hi"), msg("a", bot, "Half an ans", streaming = true, tools = listOf(tool)))

    val stored = ChatViewModel.settleStreaming(cut, "Half an answer, whole.")
    assertEquals("Half an answer, whole.", stored[1].text)
    assertFalse(stored[1].streaming)
    assertTrue("a tool the turn left open is over too", stored[1].tools.single().done)

    val kept = ChatViewModel.settleStreaming(cut, null)
    assertEquals("what had streamed stays when the transcript has no answer", "Half an ans", kept[1].text)
    assertFalse(kept[1].streaming)

    val empty = listOf(msg("u", user, "hi"), msg("a", bot, "", streaming = true))
    assertEquals("an empty bubble is not left behind", listOf(empty[0]), ChatViewModel.settleStreaming(empty, null))

    val done = listOf(msg("u", user, "hi"), msg("a", bot, "done"))
    assertEquals("finished messages are not touched", done, ChatViewModel.settleStreaming(done, "other"))
  }

  @Test fun lastAnswerIsTheTranscriptsEndOnlyWhenTheBotWroteIt() {
    fun rows(vararg r: Pair<String, String>) = org.json.JSONArray().apply { r.forEach { put(JSONObject().put("role", it.first).put("text", it.second)) } }
    assertEquals("B", ChatViewModel.lastAnswer(rows("user" to "q", "assistant" to "A", "tool" to "x", "assistant" to "B")))
    assertNull("the turn left no answer", ChatViewModel.lastAnswer(rows("assistant" to "old", "user" to "q")))
    assertNull(ChatViewModel.lastAnswer(org.json.JSONArray()))
  }

  @Test fun onlySessionBusyHoldsAMessageForLater() {
    fun rpc(code: Int) = com.jeiel85.caduceus.data.net.RpcException("refused", code)
    assertTrue("an older Hermes takes no message during a turn: it waits for the turn's end", ChatViewModel.busyRefusal(rpc(4009)))
    assertFalse("any other refusal is an error to show", ChatViewModel.busyRefusal(rpc(4002)))
    assertFalse(ChatViewModel.busyRefusal(java.io.IOException("closed")))
  }

  @Test fun refusedResumeStopsReconnecting() {
    fun rpc(code: Int) = com.jeiel85.caduceus.data.net.RpcException("refused", code)
    assertEquals(ChatViewModel.KANBAN_OWNED, ChatViewModel.finalCode(rpc(4132)))
    assertEquals(ChatViewModel.RESUME_REFUSED, ChatViewModel.finalCode(rpc(4130)))
    assertEquals("ws_auth", ChatViewModel.finalCode(com.jeiel85.caduceus.data.net.UpgradeRefused(401)))
    assertNull("other server errors are retried as before", ChatViewModel.finalCode(rpc(-32603)))
    assertNull("a dropped connection is retried", ChatViewModel.finalCode(java.io.IOException("closed")))
    assertNull(ChatViewModel.finalCode(com.jeiel85.caduceus.data.net.UpgradeRefused(503)))
  }

  @Test fun authKindSurvivesStorage() {
    val list = listOf(tokenServer(), tokenServer().copy(id = "p", auth = AuthKind.PASSWORD))
    assertEquals(list, ServerStore.decode(ServerStore.encode(list)))
  }

  @Test fun proxyHeaderParsing() {
    assertEquals(
      ProxyHeaders.Parsed.Ok(mapOf("CF-Access-Client-Id" to "a.b", "X-Extra" to "v: with colon")),
      ProxyHeaders.parse("CF-Access-Client-Id: a.b\n\n  X-Extra:  v: with colon  "),
    )
    assertEquals(ProxyHeaders.Parsed.Bad(2, reserved = true), ProxyHeaders.parse("A: 1\nAuthorization: Basic x"))
    assertEquals(ProxyHeaders.Parsed.Bad(1, reserved = false), ProxyHeaders.parse("no colon here"))
    assertEquals(ProxyHeaders.Parsed.Bad(1, reserved = false), ProxyHeaders.parse("Bad Name: v"))
    assertEquals(ProxyHeaders.Parsed.Bad(1, reserved = true), ProxyHeaders.parse("Sec-WebSocket-Key: x"))
  }

  @Test fun versions() {
    assertEquals(0 to 23, parseVersion("v0.23.4-canary"))
    assertNull(parseVersion("dev"))
    assertTrue(isSupportedVersion("0.23.0"))
    assertTrue(isSupportedVersion("1.0.0"))
    assertTrue("unknown is not blocked", isSupportedVersion("dev"))
    assertFalse(isSupportedVersion("0.22.9"))
  }

  @Test fun sessionPages() {
    val page = parseSessions(
      """{"sessions":[{"id":"a","title":null,"preview":"p","started_at":10,"last_active":50,"pinned":true,"message_count":3,"source":"cli"},
         {"id":"b","started_at":20}],"total":120,"limit":50,"offset":0}""",
      searched = false,
    )
    assertEquals(120, page.total)
    assertEquals("", page.items[0].title)
    assertEquals(50.0, page.items[0].lastActiveEpochSec, 0.0)
    assertTrue(page.items[0].pinned)
    assertEquals(20.0, page.items[1].lastActiveEpochSec, 0.0)
    assertNull(parseSessions("""{"results":[{"session_id":"c","snippet":"hit"}]}""", searched = true).total)
    assertEquals("hit", parseSessions("""{"results":[{"session_id":"c","snippet":"hit"}]}""", searched = true).items.single().preview)
  }

  @Test fun markdownTables() {
    val blocks = com.jeiel85.caduceus.ui.chat.MarkdownParser.parse(
      "Usage:\n\n| Model | Cost |\n|---|---:|\n| sonnet | \$0.82 |\n| a\\|b |\n\nafter",
    )
    val t = blocks[1] as com.jeiel85.caduceus.ui.chat.MdBlock.Table
    assertEquals(listOf("Model", "Cost"), t.header)
    assertEquals(listOf(listOf("sonnet", "\$0.82"), listOf("a|b", "")), t.rows)
    assertEquals(com.jeiel85.caduceus.ui.chat.MdBlock.Paragraph("after"), blocks[2])
    // A rule under ordinary text is not a table.
    assertTrue(com.jeiel85.caduceus.ui.chat.MarkdownParser.parse("a | b\n---").none { it is com.jeiel85.caduceus.ui.chat.MdBlock.Table })
  }

  @Test fun backoffGrowsAndCaps() {
    assertEquals(1_000L, ChatViewModel.backoffMs(0, jitter = 0.5))
    assertEquals(8_000L, ChatViewModel.backoffMs(3, jitter = 0.5))
    assertEquals(30_000L, ChatViewModel.backoffMs(12, jitter = 0.5))
    assertEquals(800L, ChatViewModel.backoffMs(0, jitter = 0.0))
    assertEquals(36_000L, ChatViewModel.backoffMs(9, jitter = 1.0))
  }

  @Test fun clarifyParsingAndAnswer() {
    val params = JSONObject(
      """{"session_id":"s1","questions":[
        {"qid":"q0","question":"Which branch?","choices":["main (Recommended)","dev"]},
        {"qid":"q1","question":"Labels?","choices":["bug","ui"],"multi_select":true},
        {"qid":"q2","question":"Anything else?"},
        {"qid":"","question":"dropped"},
        {"qid":"q4","question":"   "}]}""",
    )
    val req = ChatViewModel.parseClarify(ServerRequest("srq-1", "clarify", params))!!
    assertEquals(listOf("q0", "q1", "q2"), req.questions.map { it.qid })
    assertTrue(req.questions[1].multiSelect)
    assertFalse("multi-select needs choices", req.questions[2].multiSelect)
    val result = ChatViewModel.clarifyResult(req, mapOf("q0" to "main", "q1" to listOf("bug", "ui")))
    assertEquals("submitted", result.getString("outcome"))
    val answers = result.getJSONObject("answers")
    assertEquals("main", answers.getString("q0"))
    assertEquals(2, answers.getJSONArray("q1").length())
    assertTrue("unanswered is skipped", answers.isNull("q2"))
    assertNull(ChatViewModel.parseClarify(ServerRequest("srq-2", "clarify", JSONObject().put("questions", "nope"))))
  }
}
