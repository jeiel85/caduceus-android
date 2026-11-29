package com.jeiel85.caduceus.watch

import android.content.Context
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ClarifyRequest
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SshConfig
import com.jeiel85.caduceus.data.net.RpcEvent
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.data.store.SecretBox
import com.jeiel85.caduceus.data.store.ServerStore
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.chat.InputAlerts
import kotlinx.coroutines.flow.MutableStateFlow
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

/** Background cron-result check and reply alerts (v0.3, docs/DECISIONS.md D-013). */
@RunWith(RobolectricTestRunner::class)
class ActivityCheckTest {
  private lateinit var server: MockWebServer
  /** `last_run_at` of the job the fake server reports. */
  @Volatile private var lastRun = "2026-11-29T07:30:04+09:00"
  @Volatile private var lastStatus = "ok"
  @Volatile private var acceptToken = true
  private val paths = mutableListOf<String>()

  private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).addHeader("Content-Type", "application/json").setBody(body)

  @Before fun setUp() {
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath
        synchronized(paths) { paths += path }
        val authed = acceptToken && request.getHeader("Authorization") == "Bearer good-token"
        return when (path) {
          "/api/status" -> json("""{"version":"0.23.4","gateway_running":true}""")
          "/api/auth/providers" -> json("""{"providers":[{"name":"session-token","supports_password":false}]}""")
          "/api/profiles" -> if (authed) json("""{"profiles":[]}""") else json("""{"detail":"Not authenticated"}""", 401)
          "/api/cron/jobs" -> if (!authed) json("{}", 401) else json(
            """[{"id":"w1","name":"IT 뉴스 Threads 원고","profile":"writer","profile_name":"writer","enabled":true,
                 "last_run_at":"$lastRun","last_status":"$lastStatus","last_error":${if (lastStatus == "error") "\"boom\"" else "null"}}]""",
          )
          "/api/cron/jobs/w1/runs" -> json("""{"runs":[{"id":"cron_w1_20261129","started_at":1.0,"end_reason":"completed","message_count":2}]}""")
          "/api/sessions/cron_w1_20261129/messages" -> {
            messagesProfile = request.requestUrl!!.queryParameter("profile")
            json("""{"messages":[{"id":7,"role":"assistant","content":[{"type":"text","text":"원고 3개를 올렸습니다."}]},
              {"id":5,"role":"user","content":"go"},{"id":8,"role":"assistant","content":"","tool_calls":[{"id":"t"}]}]}""")
          }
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

  private val app get() = RuntimeEnvironment.getApplication()
  private fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)

  private fun storeWithServer(): Pair<ServerStore, ServerConfig> {
    val st = ServerStore(prefs("s" + System.nanoTime()), PlainBox)
    val srv = ServerConfig(id = "a1", name = "hermes-a1", baseUrl = server.url("/").toString(), username = "", auth = AuthKind.TOKEN)
    st.upsert(srv)
    st.putSecret(srv.id, Secret.SESSION_TOKEN, "good-token")
    return st to srv
  }

  private data class Notified(val server: String, val job: CronJob, val run: String?, val result: String? = null)

  /** The profile the run's transcript was read from. */
  private var messagesProfile: String? = null

  private fun check(st: ServerStore, baselines: android.content.SharedPreferences, out: MutableList<Notified>) =
    ActivityCheck(OkHttpClient(), st, live = null, prefs = baselines) { s, j, r, res -> out += Notified(s.id, j, r, res) }

  @Test fun firstPassOnlyRecordsThenANewRunIsNotified() = runBlocking {
    val (st, _) = storeWithServer()
    val baselines = prefs("b" + System.nanoTime())
    val out = mutableListOf<Notified>()
    check(st, baselines, out).run()
    assertTrue("old runs are not news", out.isEmpty())
    assertTrue(baselines.contains(ActivityCheck.KEY_PREFIX + "a1"))

    check(st, baselines, out).run()
    assertTrue("nothing ran since", out.isEmpty())

    lastRun = "2026-11-29T08:00:02+09:00"
    check(st, baselines, out).run()
    assertEquals(1, out.size)
    assertEquals("IT 뉴스 Threads 원고", out[0].job.name)
    assertEquals("writer", out[0].job.profile)
    assertEquals("cron_w1_20261129", out[0].run)
    assertEquals("the run's final answer, not a tool step", "원고 3개를 올렸습니다.", out[0].result)
    assertEquals("read in the job's profile", "writer", messagesProfile)

    check(st, baselines, out).run()
    assertEquals("the same run is told once", 1, out.size)
  }

  @Test fun sshServersAreSkippedAndAFailingServerDoesNotStopTheOthers() = runBlocking {
    val (st, _) = storeWithServer()
    st.upsert(ServerConfig(id = "tun", name = "tunnel", baseUrl = "", username = "u", ssh = SshConfig(host = "127.0.0.1", port = 1, user = "x")))
    val dead = ServerConfig(id = "dead", name = "dead", baseUrl = "http://127.0.0.1:1/", username = "", auth = AuthKind.TOKEN)
    st.upsert(dead)
    st.putSecret(dead.id, Secret.SESSION_TOKEN, "t")
    val baselines = prefs("b" + System.nanoTime())
    baselines.edit().putString(ActivityCheck.KEY_PREFIX + "removed", "{}").apply()
    check(st, baselines, mutableListOf()).run()
    assertTrue(baselines.contains(ActivityCheck.KEY_PREFIX + "a1"))
    assertFalse(baselines.contains(ActivityCheck.KEY_PREFIX + "tun"))
    assertFalse(baselines.contains(ActivityCheck.KEY_PREFIX + "dead"))
    assertFalse("a deleted server's baseline is dropped", baselines.contains(ActivityCheck.KEY_PREFIX + "removed"))
  }

  @Test fun signedOutServerKeepsItsBaseline() = runBlocking {
    val (st, _) = storeWithServer()
    val baselines = prefs("b" + System.nanoTime())
    val out = mutableListOf<Notified>()
    check(st, baselines, out).run()
    val before = baselines.getString(ActivityCheck.KEY_PREFIX + "a1", null)
    acceptToken = false
    lastRun = "2026-11-29T09:00:00+09:00"
    check(st, baselines, out).run()
    assertEquals(before, baselines.getString(ActivityCheck.KEY_PREFIX + "a1", null))
    acceptToken = true
    check(st, baselines, out).run()
    assertEquals("the run is told once the sign-in works again", 1, out.size)
  }

  @Test fun diffRules() {
    fun job(id: String, last: String?) = CronJob(id, id, "", true, false, "default", "ok", last, null, null, "")
    assertTrue(CronWatch.diff(null, listOf(job("a", "t1"))).finished.isEmpty())
    val base = mapOf("default/a" to "t1", "default/b" to "")
    val o = CronWatch.diff(base, listOf(job("a", "t2"), job("b", null), job("c", "t9")))
    assertEquals(listOf("a"), o.finished.map { it.id })
    assertEquals(mapOf("default/a" to "t2", "default/b" to "", "default/c" to "t9"), o.baseline)
    assertEquals(listOf("b"), CronWatch.diff(base, listOf(job("b", "t3"))).finished.map { it.id })
    assertEquals(base, CronWatch.decode(CronWatch.encode(base)))
    assertNull(CronWatch.decode("not json"))
    assertEquals(R.string.watch_cron_failed, CronWatch.statusText("error"))
    assertEquals(R.string.watch_cron_delivery_failed, CronWatch.statusText("delivery_failed"))
    assertEquals(R.string.watch_cron_done, CronWatch.statusText("ok"))
  }

  private class RecordingAlerts : InputAlerts {
    val replies = mutableListOf<Triple<String?, String, Boolean>>()
    override fun approval(req: ApprovalRequest, chatTitle: String) = Unit
    override fun clarify(req: ClarifyRequest, chatTitle: String) = Unit
    override fun clear(requestId: String) = Unit
    override fun replied(sessionId: String?, profile: String?, chatTitle: String, text: String, failed: Boolean) { replies += Triple(sessionId, text, failed) }
    override fun clearReply(sessionId: String) = Unit
  }

  @Test fun finishedReplyIsNotifiedOnlyInTheBackground() {
    val (st, _) = storeWithServer()
    val alerts = RecordingAlerts()
    val fg = MutableStateFlow(false)
    val vm = ChatViewModel(Connection(OkHttpClient(), st), "stored-1", "default", "Chat", alerts, fg)
    vm.onEvent(RpcEvent("message.start", "", JSONObject().put("turn_id", "t1")))
    vm.onEvent(RpcEvent("message.delta", "", JSONObject().put("text", "Done: 3 items")))
    vm.onEvent(RpcEvent("message.complete", "", JSONObject().put("status", "complete")))
    assertEquals(listOf(Triple<String?, String, Boolean>("stored-1", "Done: 3 items", false)), alerts.replies)

    fg.value = true
    vm.onEvent(RpcEvent("message.complete", "", JSONObject().put("text", "seen on screen")))
    assertEquals("no alert while the chat is on screen", 1, alerts.replies.size)

    fg.value = false
    vm.onEvent(RpcEvent("message.complete", "", JSONObject().put("status", "error").put("text", "rate limited")))
    assertEquals(Triple<String?, String, Boolean>("stored-1", "rate limited", true), alerts.replies.last())
  }
}
