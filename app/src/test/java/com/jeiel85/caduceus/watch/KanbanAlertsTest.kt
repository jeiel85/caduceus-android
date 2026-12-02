package com.jeiel85.caduceus.watch

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.store.BotNames
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.data.store.SecretBox
import com.jeiel85.caduceus.data.store.ServerStore
import com.jeiel85.caduceus.push.HookAlerts
import com.jeiel85.caduceus.push.HookEvent
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.ui.notify.AlertHistory
import com.jeiel85.caduceus.ui.notify.AlertHistoryLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * Kanban alerts (docs/DECISIONS.md D-022): which board changes are news, the 15-minute pass, the ntfy
 * hook events, and the notification with its Reply action.
 */
@RunWith(RobolectricTestRunner::class)
class KanbanAlertsTest {
  private val app get() = RuntimeEnvironment.getApplication()

  private fun card(id: String, status: String, assignee: String? = "writer", blockKind: String? = null, summary: String? = null, result: String? = null) =
    KanbanTask(id = id, title = "Card $id", assignee = assignee, status = status, blockKind = blockKind, latestSummary = summary, result = result)

  // ── what is news ─────────────────────────────────────────────────────────────

  @Test fun firstLookOnlyRecords() {
    val (states, alerts) = KanbanWatch.diff(null, listOf(card("a", KanbanStatus.BLOCKED, blockKind = "needs_input", summary = "Which?")))
    assertTrue(alerts.isEmpty())
    assertEquals(setOf("a"), states.keys)
  }

  @Test fun questionsStopsAndFinishesAreNews() {
    val before = KanbanWatch.diff(null, listOf(card("q", KanbanStatus.RUNNING), card("s", KanbanStatus.RUNNING), card("d", KanbanStatus.RUNNING))).first
    val (_, alerts) = KanbanWatch.diff(
      before,
      listOf(
        card("q", KanbanStatus.BLOCKED, blockKind = "needs_input", summary = "Korean only?"),
        card("s", KanbanStatus.BLOCKED, blockKind = null, summary = "timed out"),
        card("d", KanbanStatus.DONE, summary = "Done it"),
        // Created and finished between two passes.
        card("n", KanbanStatus.DONE, result = "New result"),
        card("r", KanbanStatus.RUNNING),
      ),
    )
    assertEquals(
      listOf("q" to KanbanWatch.Kind.ASKED, "s" to KanbanWatch.Kind.STOPPED, "d" to KanbanWatch.Kind.DONE, "n" to KanbanWatch.Kind.DONE),
      alerts.map { it.task.id to it.kind },
    )
  }

  @Test fun unchangedIsQuietButASecondQuestionIsNot() {
    val asked = card("q", KanbanStatus.BLOCKED, blockKind = "needs_input", summary = "Korean only?")
    val seen = KanbanWatch.diff(null, listOf(asked)).first
    assertTrue(KanbanWatch.diff(seen, listOf(asked)).second.isEmpty())
    val again = KanbanWatch.diff(seen, listOf(asked.copy(latestSummary = "And the tone?"))).second
    assertEquals(KanbanWatch.Kind.ASKED, again.single().kind)
  }

  @Test fun ownCardsAreNotAnnouncedAsDone() {
    val seen = KanbanWatch.diff(null, listOf(card("m", KanbanStatus.SCHEDULED, assignee = null))).first
    assertTrue(KanbanWatch.diff(seen, listOf(card("m", KanbanStatus.DONE, assignee = null, summary = "Done by hand"))).second.isEmpty())
  }

  @Test fun statesSurviveTheirEncoding() {
    val states = KanbanWatch.diff(null, listOf(card("a", KanbanStatus.BLOCKED, summary = "x"), card("b", KanbanStatus.DONE))).first
    assertEquals(states, KanbanWatch.decode(KanbanWatch.encode(states)))
    assertNull(KanbanWatch.decode(null))
  }

  @Test fun theBoardsPreviewAndTheFullSummaryShareAKey() {
    val full = "x".repeat(150) + " and more"
    val fromBoard = KanbanWatch.Alert(card("a", KanbanStatus.BLOCKED, blockKind = "needs_input", summary = full.take(120)), KanbanWatch.Kind.ASKED)
    val fromDetail = KanbanWatch.Alert(card("a", KanbanStatus.BLOCKED, blockKind = "needs_input", summary = full), KanbanWatch.Kind.ASKED)
    assertEquals(KanbanWatch.alertKey("s1", fromBoard), KanbanWatch.alertKey("s1", fromDetail))
    val other = KanbanWatch.Alert(card("a", KanbanStatus.BLOCKED, blockKind = "needs_input", summary = "Another question"), KanbanWatch.Kind.ASKED)
    assertFalse(KanbanWatch.alertKey("s1", fromBoard) == KanbanWatch.alertKey("s1", other))
  }

  // ── the 15-minute pass ───────────────────────────────────────────────────────

  private lateinit var server: MockWebServer
  @Volatile private var board: List<JSONObject> = emptyList()
  @Volatile private var kanbanInstalled = true

  private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).addHeader("Content-Type", "application/json").setBody(body)

  private fun row(id: String, status: String, blockKind: String? = null, summary: String? = null) =
    JSONObject().put("id", id).put("title", "Card $id").put("status", status).put("assignee", "writer")
      .put("block_kind", blockKind ?: JSONObject.NULL).put("latest_summary", summary ?: JSONObject.NULL)

  @Before fun setUp() {
    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val authed = request.getHeader("Authorization") == "Bearer good-token"
        return when (request.requestUrl!!.encodedPath) {
          "/api/status" -> json("""{"version":"0.23.4","gateway_running":true}""")
          "/api/auth/providers" -> json("""{"providers":[{"name":"session-token","supports_password":false}]}""")
          "/api/profiles" -> if (authed) json("""{"profiles":[]}""") else json("{}", 401)
          "/api/cron/jobs" -> if (authed) json("[]") else json("{}", 401)
          "/api/plugins/kanban/board" -> when {
            !authed -> json("{}", 401)
            !kanbanInstalled -> json("""{"detail":"Not Found"}""", 404)
            else -> json(
              JSONObject().put("columns", JSONArray().put(JSONObject().put("name", "all").put("tasks", JSONArray(board))))
                .put("assignees", JSONArray()).put("latest_event_id", 1).toString(),
            )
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

  private fun store(): ServerStore {
    val st = ServerStore(app.getSharedPreferences("ks" + System.nanoTime(), Context.MODE_PRIVATE), PlainBox)
    val srv = ServerConfig(id = "a1", name = "hermes-a1", baseUrl = server.url("/").toString(), username = "", auth = AuthKind.TOKEN)
    st.upsert(srv)
    st.putSecret(srv.id, Secret.SESSION_TOKEN, "good-token")
    return st
  }

  @Test fun theFifteenMinutePassTellsWhatChanged() = runBlocking {
    val st = store()
    val baselines = app.getSharedPreferences("kb" + System.nanoTime(), Context.MODE_PRIVATE)
    val told = mutableListOf<Pair<String, KanbanWatch.Kind>>()
    val cronCalls = mutableListOf<String>()
    fun check() = ActivityCheck(
      OkHttpClient(), st, live = null, prefs = baselines, notify = { _, j, _, _ -> cronCalls += j.id },
      cron = false, kanban = { _, alerts -> told += alerts.map { it.task.id to it.kind } },
    )
    board = listOf(row("a", KanbanStatus.RUNNING), row("b", KanbanStatus.BLOCKED, "needs_input", "Old question"))
    check().run()
    assertTrue("the first pass only records", told.isEmpty())
    assertTrue(baselines.contains(ActivityCheck.KANBAN_PREFIX + "a1"))

    board = listOf(row("a", KanbanStatus.BLOCKED, "needs_input", "Which language?"), row("b", KanbanStatus.BLOCKED, "needs_input", "Old question"))
    check().run()
    assertEquals(listOf("a" to KanbanWatch.Kind.ASKED), told)
    check().run()
    assertEquals("nothing twice", 1, told.size)
    assertTrue("cron off: jobs read for ntfy, not compared", cronCalls.isEmpty() && !baselines.contains(ActivityCheck.KEY_PREFIX + "a1"))
  }

  @Test fun aServerWithoutKanbanIsSkipped() = runBlocking {
    kanbanInstalled = false
    val baselines = app.getSharedPreferences("kn" + System.nanoTime(), Context.MODE_PRIVATE)
    var told = 0
    ActivityCheck(OkHttpClient(), store(), live = null, prefs = baselines, notify = { _, _, _, _ -> }, kanban = { _, _ -> told++ }).run()
    assertEquals(0, told)
    assertFalse(baselines.contains(ActivityCheck.KANBAN_PREFIX + "a1"))
  }

  // ── ntfy hook events ─────────────────────────────────────────────────────────

  @Test fun kanbanHookEventsParse() {
    val e = HookEvent.parse("""{"hook_event_name":"kanban_task_blocked","profile":"writer","task_id":"t_1","board":"default"}""")!!
    assertEquals(HookEvent.Kind.TASK_BLOCKED, e.kind)
    assertEquals("t_1", e.taskId)
    assertTrue(e.ours && e.finished && e.isTask)
    assertEquals(HookEvent.Kind.TASK_DONE, HookEvent.parse("""{"hook_event_name":"kanban_task_completed","profile":"research","task_id":"t_2"}""")!!.kind)
    assertFalse("no card, nothing to open", HookEvent.parse("""{"hook_event_name":"kanban_task_completed","profile":"x"}""")!!.ours)
  }

  @Test fun unknownHookEventsAreNotText() {
    assertTrue(HookEvent.isHookJson("""{"hook_event_name":"on_kanban_worker_exited","task_id":"t"}"""))
    assertNull(HookEvent.parse("""{"hook_event_name":"on_kanban_worker_exited","task_id":"t"}"""))
    assertFalse(HookEvent.isHookJson("Cronjob Response: x"))
    assertFalse(HookEvent.isHookJson("""{"type":"caduceus.alert","text":"hi"}"""))
  }

  @Test fun aHookCardIsReadOnceAndOnlyWhenWanted() {
    val history = AlertHistory(app.getSharedPreferences("kh" + System.nanoTime(), Context.MODE_PRIVATE))
    val names = BotNames(app.getSharedPreferences("kn" + System.nanoTime(), Context.MODE_PRIVATE))
    val notifier = ActivityNotifier(app, history, names)
    val foreground = MutableStateFlow(false)
    var tasks = true
    val filled = mutableListOf<String>()
    val srv = ServerConfig(id = "s1", name = "hermes-a1", baseUrl = "http://x/", username = "")
    val alerts = HookAlerts({ true }, foreground, { srv }, names, notifier, { _, _, _ -> }, wantsTasks = { tasks }, fillTask = { _, e -> filled += e.taskId })
    val blocked = HookEvent(HookEvent.Kind.TASK_BLOCKED, "writer", "", "kanban", taskId = "t_1")
    alerts.handle(blocked)
    alerts.handle(blocked)
    assertEquals("a repeat within seconds is dropped", listOf("t_1"), filled)
    foreground.value = true
    alerts.handle(blocked.copy(taskId = "t_2"))
    foreground.value = false
    tasks = false
    alerts.handle(blocked.copy(taskId = "t_3"))
    assertEquals(listOf("t_1"), filled)
  }

  // ── the notification ─────────────────────────────────────────────────────────

  @Test fun aQuestionRingsUnderItsBotWithReplyAndOpensTheCard() {
    val history = AlertHistory(app.getSharedPreferences("kq" + System.nanoTime(), Context.MODE_PRIVATE))
    val names = BotNames(app.getSharedPreferences("kq" + System.nanoTime(), Context.MODE_PRIVATE))
    names.put("s1", listOf(Profile("writer", "m", "p", false, true, 0, "", displayName = "에스라", botTitle = "에스라 · 글쓰기")))
    val notifier = ActivityNotifier(app, history, names)
    val task = card("t_9", KanbanStatus.BLOCKED, blockKind = "needs_input", summary = "**Korean** only, or English too?")
    notifier.task("s1", "hermes-a1", KanbanWatch.Alert(task, KanbanWatch.Kind.ASKED))
    val n: Notification = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
    assertEquals(com.jeiel85.caduceus.ui.notify.InputNotifier.CHANNEL, n.channelId)
    val reply = n.actions?.singleOrNull()
    assertNotNull("a Reply action", reply)
    assertNotNull("with a text field", reply!!.remoteInputs?.singleOrNull())
    val entry = history.entries.value.single()
    assertEquals(AlertEntry.KIND_TASK, entry.kind)
    assertEquals("Korean only, or English too?", entry.body)
    assertEquals("t_9", entry.openChat()!!.taskId)
    // The notification center keeps the card across restarts.
    assertEquals("t_9", AlertHistoryLog.parse(AlertHistoryLog.serialize(history.entries.value)).single().taskId)
  }

  @Test fun aStopSaysSoAndAFinishHasNoReply() {
    val history = AlertHistory(app.getSharedPreferences("ks2" + System.nanoTime(), Context.MODE_PRIVATE))
    val notifier = ActivityNotifier(app, history, BotNames(app.getSharedPreferences("ks3" + System.nanoTime(), Context.MODE_PRIVATE)))
    notifier.task("s1", "hermes-a1", KanbanWatch.Alert(card("s", KanbanStatus.BLOCKED, summary = "worker timed out"), KanbanWatch.Kind.STOPPED))
    notifier.task("s1", "hermes-a1", KanbanWatch.Alert(card("d", KanbanStatus.DONE, result = "Draft ready"), KanbanWatch.Kind.DONE))
    val posted = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    assertEquals(2, posted.size)
    assertTrue(posted.all { it.actions.isNullOrEmpty() })
    val bodies = history.entries.value.associate { it.taskId to it.body }
    assertTrue(bodies["s"]!!.endsWith("worker timed out"))
    assertEquals("Draft ready", bodies["d"])
    assertTrue(history.entries.value.first { it.taskId == "s" }.failed)
  }

  @Test fun turningTaskAlertsOffClearsTheOnesUpAndNothingElse() {
    val history = AlertHistory(app.getSharedPreferences("kc" + System.nanoTime(), Context.MODE_PRIVATE))
    val notifier = ActivityNotifier(app, history, BotNames(app.getSharedPreferences("kc" + System.nanoTime(), Context.MODE_PRIVATE)))
    notifier.task("s1", "hermes-a1", KanbanWatch.Alert(card("d", KanbanStatus.DONE, result = "Draft ready"), KanbanWatch.Kind.DONE))
    notifier.inputNeeded(com.jeiel85.caduceus.ui.notify.OpenChat("s1", "sess", "writer", "chat"), "writer", clarify = false, prompt = "ok?", requestId = "r1")
    val nm = app.getSystemService(NotificationManager::class.java)
    assertEquals(2, shadowOf(nm).allNotifications.size)
    notifier.clearTasks()
    val left = shadowOf(nm).activeNotifications
    assertEquals("the approval stays", listOf(ActivityNotifier.TAG_INPUT), left.map { it.tag })
  }

  @Test fun anNtfyApprovalIsNotTaggedLikeTheSocketOnesAppStartClears() {
    // CaduceusApp.onCreate cancels InputNotifier.TAG: those requests die with the process, ntfy ones do not (#53).
    assertTrue(ActivityNotifier.TAG_INPUT != com.jeiel85.caduceus.ui.notify.InputNotifier.TAG)
  }
}
