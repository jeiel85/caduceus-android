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
  /** `/api/cron/jobs` answers 500. */
  @Volatile private var cronBroken = false
  /** The job's run history, newest first: by default one agent run (a session). */
  @Volatile private var runs = """{"runs":[{"id":"cron_w1_20261129","started_at":1.0,"end_reason":"completed","message_count":2}]}"""
  @Volatile private var answer = "원고 3개를 올렸습니다."
  @Volatile private var runsProfile: String? = null
  private val paths = mutableListOf<String>()
  /** The host alert log folder `/opt/alerts`: file name to content. */
  private val alertFiles = java.util.concurrent.ConcurrentHashMap<String, String>()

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
          "/api/fs/list" -> json(JSONObject().put("entries", org.json.JSONArray(alertFiles.keys.sorted().map {
            JSONObject().put("name", it).put("path", "/opt/alerts/$it").put("isDirectory", false)
          })).toString())
          "/api/fs/read-text" -> alertFiles[request.requestUrl!!.queryParameter("path")!!.substringAfterLast('/')]
            ?.let { json(JSONObject().put("text", it).toString()) } ?: json("{}", 404)
          "/api/profiles" -> if (authed) json("""{"profiles":[{"name":"mail","bot_title":"뵈뵈 · 메일"}]}""") else json("""{"detail":"Not authenticated"}""", 401)
          "/api/cron/jobs" -> if (!authed) json("{}", 401) else if (cronBroken) json("{}", 500) else json(
            """[{"id":"w1","name":"IT 뉴스 Threads 원고","profile":"writer","profile_name":"writer","enabled":true,
                 "last_run_at":"$lastRun","last_status":"$lastStatus","last_error":${if (lastStatus == "error") "\"boom\"" else "null"}}]""",
          )
          "/api/cron/jobs/w1/runs" -> {
            runsProfile = request.requestUrl!!.queryParameter("profile")
            json(runs)
          }
          "/api/sessions/cron_w1_20261129/messages" -> {
            messagesProfile = request.requestUrl!!.queryParameter("profile")
            json("""{"messages":[{"id":7,"role":"assistant","content":[{"type":"text","text":"$answer"}]},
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
    ActivityCheck(OkHttpClient(), st, live = null, prefs = baselines, notify = { s, j, r, res -> out += Notified(s.id, j, r, res) })

  @Test fun hostAlertLogIsReadUnderTheSendingBot() = runBlocking {
    val (st, _) = storeWithServer()
    val baselines = prefs("al" + System.nanoTime())
    val alerts = mutableListOf<AlertLog.Entry>()
    val names = mutableListOf<String>()
    val check = ActivityCheck(OkHttpClient(), st, live = null, prefs = baselines, notify = { _, _, _, _ -> },
      alertDir = "/opt/alerts/", alert = { _, e -> alerts += e }, names = { _, p -> names += p.map { it.label } })
    suspend fun pass() = check.run()
    alertFiles["alerts-2026-11-30.log"] = "=== 2026-11-30 07:00:00 KST [mail]\nold\n\n"
    pass()
    assertTrue("the first pass only records where the log ends", alerts.isEmpty())
    alertFiles["alerts-2026-11-30.log"] = alertFiles["alerts-2026-11-30.log"] + "=== 2026-11-30 11:17:02 KST [mail]\n[개발] 새 메일\n\n"
    alertFiles["alerts-2026-12-01.log"] = "=== 2026-12-01 00:05:00 KST\n서버 정상\n\n"
    pass()
    assertEquals(listOf("[개발] 새 메일" to "mail", "서버 정상" to null), alerts.map { it.text to it.profile })
    assertEquals("names refreshed for the alert", listOf("뵈뵈 · 메일"), names)
    pass()
    assertEquals("nothing twice", 2, alerts.size)
  }

  @Test fun aFailingCronListDoesNotHoldBackTheAlertLog() = runBlocking {
    val (st, _) = storeWithServer()
    val alerts = mutableListOf<AlertLog.Entry>()
    val check = ActivityCheck(OkHttpClient(), st, live = null, prefs = prefs("cb" + System.nanoTime()), notify = { _, _, _, _ -> },
      alertDir = "/opt/alerts/", alert = { _, e -> alerts += e }, names = { _, _ -> })
    alertFiles["alerts-2026-12-03.log"] = "=== 2026-12-03 01:00:00 KST [mail]\nold\n\n"
    check.run()
    cronBroken = true
    alertFiles["alerts-2026-12-03.log"] = alertFiles["alerts-2026-12-03.log"] + "=== 2026-12-03 02:00:00 KST [mail]\ndisk almost full\n\n"
    check.run()
    assertEquals(listOf("disk almost full"), alerts.map { it.text })
  }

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
    assertEquals("runs looked up in the job's profile", "writer", runsProfile)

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

  /** One finished run after a first pass that only records; returns what was notified. */
  private var runNo = 0

  private fun oneRun(): List<Notified> = runBlocking {
    val (st, _) = storeWithServer()
    val baselines = prefs("b" + System.nanoTime())
    val out = mutableListOf<Notified>()
    check(st, baselines, out).run()
    lastRun = "2026-11-29T10:00:0${++runNo}+09:00"
    check(st, baselines, out).run()
    assertTrue("the baseline moves on whether or not it was told", baselines.getString(ActivityCheck.KEY_PREFIX + "a1", "")!!.contains(lastRun))
    out
  }

  private fun docRun(preview: String) =
    """{"runs":[{"id":"cron_output:w1:2026-11-29_10-00-00","source":"cron_output","started_at":2.0,"message_count":0,
        "preview":"$preview"},{"id":"cron_w1_20261129","started_at":1.0,"end_reason":"completed","message_count":2}]}"""

  @Test fun unchangedMonitorTickIsNotTold() {
    // Hermes v0.23.4 cron/scheduler._apply_monitor_gate: no agent run, no delivery, only this doc.
    runs = docRun("# Cron Job: GitHub CI 감시 **Job ID:** w1 **Run Time:** 2026-11-29 10:00:00 **Mode:** monitor **Status:** no_change (agent run suppressed)")
    assertTrue(oneRun().isEmpty())
  }

  @Test fun suppressedSessionTickIsNotTold() {
    // Newer Hermes (cron/scheduler_session_cleanup._end_suppressed_cron_session): the unchanged
    // monitor tick is an empty session ended "cron_suppressed", and it wins over the no_change doc.
    runs = """{"runs":[{"id":"local-a14495b2","source":"cron","started_at":2.0,"title":"GitHub CI 감시 · Dec 01 08:48",
        "preview":"","end_reason":"cron_suppressed","message_count":0},
        {"id":"cron_w1_20261129","started_at":1.0,"end_reason":"cron_complete","message_count":2}]}"""
    assertTrue("no '실행을 마쳤습니다' for a tick Hermes delivered nothing for", oneRun().isEmpty())
    lastStatus = "error"
    assertEquals("a failed run is always told", 1, oneRun().size)
  }

  @Test fun silentAnswerIsNotToldButAFailureIs() {
    answer = "[SILENT]"
    assertTrue(oneRun().isEmpty())
    lastStatus = "error"
    assertEquals("a failed run is always told", 1, oneRun().size)
  }

  @Test fun scriptOnlyRunCarriesItsOutputAndNoSession() {
    runs = docRun("# Cron Job: 디스크 확인 **Job ID:** w1 **Run Time:** 2026-11-29 10:00:00 **Mode:** no_agent (script) --- /data 91% used")
    val out = oneRun()
    assertEquals(1, out.size)
    assertNull("an output doc is no conversation to open", out[0].run)
    assertEquals("/data 91% used", out[0].result)
  }

  @Test fun silenceRules() {
    listOf("[SILENT]", "  `[SILENT]`  ", "silent.", "NO_REPLY", "[SILENT] 새 실패 없음", "목록이 줄기만 했습니다.\n[SILENT]", "**[SILENT]**")
      .forEach { assertTrue(it, CronWatch.isSilence(it)) }
    listOf("", "🔴 CI 실패\n- markleaf | CI | main", "a reply that quotes [SILENT] mid-sentence", "Silent retry succeeded")
      .forEach { assertFalse(it, CronWatch.isSilence(it)) }
    assertTrue(CronWatch.isSilentDoc("**Mode:** no_agent (script) **Status:** silent (empty output)"))
    assertFalse(CronWatch.isSilentDoc("**Mode:** monitor **Status:** monitor source failed boom"))
    assertNull(CronWatch.docText("# Cron Job: x **Job ID:** a **Run Time:** t **Mode:** monitor"))
    assertEquals("monitor source failed boom", CronWatch.docText("# Cron Job: x **Job ID:** a **Run Time:** t **Mode:** monitor **Status:** monitor source failed boom")
      ?.let(com.jeiel85.caduceus.ui.notify.ActivityNotifier::plainText))
    assertEquals("Script-only run", CronWatch.docText("Script-only run"))
  }

  @Test fun onlySessionRowsAreConversations() {
    // Automations > run history opens a row only when it is a session (v0.5.2).
    assertTrue(com.jeiel85.caduceus.data.model.CronRun("cron_w1_20261129", 1.0, "completed", 2, source = "cron").isSession)
    assertTrue("older servers send no source", com.jeiel85.caduceus.data.model.CronRun("20261128_073000_r1", 1.0, "completed", 2).isSession)
    assertFalse(com.jeiel85.caduceus.data.model.CronRun("cron_output:w1:2026-11-29_10-00-00", 2.0, "", 0, source = "cron_output").isSession)
    assertFalse("the id alone marks a doc", com.jeiel85.caduceus.data.model.CronRun("cron_output:w1:latest", 2.0, "", 0).isSession)
    assertFalse(com.jeiel85.caduceus.data.model.CronRun("", 2.0, "", 0).isSession)
    val tick = com.jeiel85.caduceus.data.model.CronRun("local-a14495b2", 2.0, "cron_suppressed", 0, source = "cron")
    assertFalse("a suppressed tick has no conversation", tick.isSession)
    assertTrue(tick.suppressed)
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
