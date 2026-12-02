package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.net.ApiException
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.KanbanApi
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.data.net.parseKanbanBoard
import com.jeiel85.caduceus.data.net.parseKanbanDetail
import com.jeiel85.caduceus.data.net.parseKanbanWorkflow
import com.jeiel85.caduceus.ui.kanban.KanbanRules
import com.jeiel85.caduceus.ui.kanban.NoteKind
import com.jeiel85.caduceus.ui.kanban.TaskGroup
import com.jeiel85.caduceus.ui.kanban.TaskSection
import com.jeiel85.caduceus.ui.kanban.TimelineItem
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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The Tasks tab (Hermes kanban plugin, D-020). Parsing runs on payloads saved from hermes-a1's
 * v0.23.4 plugin on 2026-12-01 (src/test/resources/kanban); the verbs run against MockWebServer
 * with the server rules the app works around: a bare `todo` gets promoted, `done` needs evidence
 * and is not a move from `scheduled`.
 */
@RunWith(RobolectricTestRunner::class)
class KanbanTest {
  private fun fixture(name: String): String = javaClass.classLoader!!.getResource("kanban/$name")!!.readText()

  // ── parsing (real payloads) ───────────────────────────────────────────────────

  @Test fun boardOutputFallsBackToTheRunSummary() {
    val board = parseKanbanBoard(fixture("board.json"))
    assertEquals(3, board.tasks.size)
    assertEquals(36L, board.latestEventId)
    assertTrue("writer" in board.assignees)
    // The research bot left its answer only in the run summary (result empty)...
    val summaryOnly = board.tasks.first { it.id == "t_d8643cc7" }
    assertNull(summaryOnly.result)
    assertTrue(summaryOnly.output!!.startsWith("디스크"))
    // ...the writer put the draft in result, and a "what I did" line in the summary.
    val withResult = board.tasks.first { it.id == "t_b1b1541d" }
    assertTrue(withResult.output!!.startsWith("[한국어]"))
    assertEquals(1, withResult.commentCount)
    assertEquals(1, board.tasks.first { it.id == "t_d8643cc7" }.children)
  }

  @Test fun timelineKeepsWhatAPersonCaresAbout() {
    val d = parseKanbanDetail(fixture("task_answered.json"))
    val items = KanbanRules.timeline(d)
    val shape = items.map {
      when (it) {
        is TimelineItem.Note -> it.kind.name
        is TimelineItem.Asked -> "ASKED"
        is TimelineItem.Comment -> "COMMENT"
      }
    }
    // 17 server events; claim/spawn/heartbeat/worker rows and `commented` are left out.
    assertEquals(listOf("CREATED", "STARTED", "ASKED", "COMMENT", "RESUMED", "STARTED", "COMPLETED"), shape)
    val asked = items.filterIsInstance<TimelineItem.Asked>().single()
    assertTrue(asked.question.contains("한국어만 쓸까요"))
    assertEquals("caduceus-test", items.filterIsInstance<TimelineItem.Comment>().single().author)
  }

  @Test fun detailResolvesLinkedTitles() {
    val d = parseKanbanDetail(fixture("task_child.json"))
    assertEquals("서버 상태 3줄 요약", d.parents.single().title)
    assertEquals(KanbanStatus.DONE, d.parents.single().status)
    assertTrue(d.children.isEmpty())
    assertTrue(KanbanRules.timeline(d).any { it is TimelineItem.Note && it.kind == NoteKind.WAITING_PARENTS })
  }

  @Test fun workflowAllowsOnlyHumanMoves() {
    val w = parseKanbanWorkflow(fixture("workflow.json"))
    assertTrue(w.canMove(KanbanStatus.READY, KanbanStatus.DONE))
    assertTrue(w.canMove(KanbanStatus.BLOCKED, KanbanStatus.READY))
    assertTrue(w.canMove(KanbanStatus.READY, KanbanStatus.SCHEDULED))
    assertFalse(w.canMove(KanbanStatus.SCHEDULED, KanbanStatus.DONE))
    assertFalse(w.canMove(KanbanStatus.TODO, KanbanStatus.DONE))
    assertFalse(w.canMove(KanbanStatus.READY, KanbanStatus.RUNNING))
    assertFalse(w.canMove(KanbanStatus.TRIAGE, KanbanStatus.REVIEW))
  }

  // ── grouping ─────────────────────────────────────────────────────────────────

  private fun card(id: String, status: String, assignee: String? = "writer", blockKind: String? = null) =
    KanbanTask(id = id, title = id, assignee = assignee, status = status, blockKind = blockKind)

  @Test fun groupsPutWhatWaitsOnTheUserFirst() {
    val tasks = listOf(
      card("asked", KanbanStatus.BLOCKED, blockKind = "needs_input"),
      card("failed", KanbanStatus.BLOCKED, blockKind = null),
      card("mine", KanbanStatus.SCHEDULED, assignee = null),
      card("held", KanbanStatus.SCHEDULED),
      card("queued", KanbanStatus.READY),
      card("waits", KanbanStatus.TODO),
      card("idea", KanbanStatus.TRIAGE),
      card("running", KanbanStatus.RUNNING),
      card("review", KanbanStatus.REVIEW),
      card("done", KanbanStatus.DONE),
      card("archived", KanbanStatus.ARCHIVED),
    )
    assertEquals(3, KanbanRules.needsYou(tasks))
    assertEquals(
      listOf(TaskSection.ASKED, TaskSection.STOPPED, TaskSection.MINE),
      KanbanRules.sections(tasks, TaskGroup.NEEDS_YOU).map { it.first },
    )
    assertEquals(
      listOf(TaskSection.READY, TaskSection.AFTER_PARENTS, TaskSection.HELD, TaskSection.IDEA),
      KanbanRules.sections(tasks, TaskGroup.WAITING).map { it.first },
    )
    assertEquals(2, KanbanRules.count(tasks, TaskGroup.ACTIVE))
    assertNull(KanbanRules.section(tasks.last()))
    // A user's own card that is done is history, not a task waiting on them.
    assertEquals(TaskSection.DONE, KanbanRules.section(card("mineDone", KanbanStatus.DONE, assignee = null)))
  }

  // ── verbs against the server rules ───────────────────────────────────────────

  private lateinit var server: MockWebServer
  private val seen = mutableListOf<Pair<String, String>>()
  private var refuseDone = false
  /** Moves into these statuses answer 503. */
  private var down = emptySet<String>()

  private fun taskJson(status: String, assignee: String? = null) =
    """{"task":{"id":"t_1","title":"x","status":"$status","assignee":${assignee?.let { "\"$it\"" } ?: "null"}}}"""

  @Before fun setUp() {
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val body = request.body.readUtf8()
        seen += "${request.method} ${request.requestUrl!!.encodedPath}" to body
        val json = if (body.isNotEmpty()) JSONObject(body) else JSONObject()
        return when {
          request.method == "POST" && request.path!!.endsWith("/comments") -> ok("""{"ok":true}""")
          request.method == "POST" -> ok(taskJson("ready", json.optString("assignee").ifEmpty { null }))
          request.method == "DELETE" -> ok("""{"ok":true}""")
          request.method == "PATCH" && json.optString("status") in down -> MockResponse().setResponseCode(503)
          request.method == "PATCH" && json.optString("status") == "done" && refuseDone ->
            MockResponse().setResponseCode(409).setBody("""{"detail":"cannot move t_1 to 'done': unsatisfied parent dependencies: t_0 (running)"}""")
          request.method == "PATCH" -> ok(taskJson(json.optString("status").ifEmpty { "scheduled" }, json.optString("assignee").ifEmpty { null }))
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
  }

  @After fun tearDown() { server.shutdown() }

  private fun ok(body: String) = MockResponse().addHeader("Content-Type", "application/json").setBody(body)

  private fun api(): KanbanApi {
    val tokens = object : TokenSource { override fun token() = "t"; override fun invalidate() = Unit }
    return KanbanApi(HermesApi(OkHttpClient(), server.url("/"), tokens))
  }

  private fun calls() = seen.map { it.first.removePrefix("PATCH /api/plugins/kanban").removePrefix("POST /api/plugins/kanban").let { p -> it.first.substringBefore(' ') + " " + p } to it.second }

  @Test fun startedCardIsOneCreateWithItsBot() {
    api().create("Draft notes", null, "writer", start = true)
    assertEquals(1, seen.size)
    assertEquals("writer", JSONObject(seen.single().second).getString("assignee"))
  }

  @Test fun heldCardIsParkedBeforeItGetsABot() {
    api().create("Update deps", "Only the BOM", "dev", start = false)
    val c = calls()
    assertEquals(listOf("POST /tasks", "PATCH /tasks/t_1", "PATCH /tasks/t_1"), c.map { it.first })
    // Created without a bot, so no dispatcher tick can take it before it is parked.
    assertFalse(JSONObject(c[0].second).has("assignee"))
    assertEquals("Only the BOM", JSONObject(c[0].second).getString("body"))
    assertEquals("scheduled", JSONObject(c[1].second).getString("status"))
    assertEquals("dev", JSONObject(c[2].second).getString("assignee"))
  }

  @Test fun ownCardStaysWithoutABot() {
    api().create("Replace screenshots", null, null, start = true)
    val c = calls()
    assertEquals(listOf("POST /tasks", "PATCH /tasks/t_1"), c.map { it.first })
    assertEquals("scheduled", JSONObject(c[1].second).getString("status"))
  }

  @Test fun completingAHeldCardGoesThroughReadyWithEvidence() {
    api().complete(card("t_1", KanbanStatus.SCHEDULED, assignee = null), "  Done by hand ")
    val c = calls()
    assertEquals("ready", JSONObject(c[0].second).getString("status"))
    val done = JSONObject(c[1].second)
    assertEquals("done", done.getString("status"))
    assertEquals("Done by hand", done.getString("summary"))
    assertFalse("a hand-finished card keeps the bot's result", done.has("result"))
  }

  @Test fun aHeldCardThatCouldNotBeParkedIsTakenBack() {
    down = setOf("scheduled")
    assertTrue(runCatching { api().create("Update deps", null, "dev", start = false) }.isFailure)
    assertEquals("created, not parked, deleted: nothing is left for a bot to start or a retry to double",
      listOf("POST", "PATCH", "DELETE"), seen.map { it.first.substringBefore(' ') })
    assertTrue(seen.last().first.endsWith("/tasks/t_1"))
  }

  @Test fun aCardThatCouldNotBeFinishedLeavesReadyAgain() {
    refuseDone = true
    assertTrue(runCatching { api().complete(card("t_1", KanbanStatus.SCHEDULED, assignee = null), "x") }.isFailure)
    assertEquals(listOf("ready", "done", "scheduled"), seen.map { JSONObject(it.second).getString("status") })
  }

  @Test fun aCardThatCannotGoBackWhereItWasIsParked() {
    refuseDone = true
    down = setOf("todo")
    assertTrue(runCatching { api().complete(card("t_1", KanbanStatus.TODO), "x") }.isFailure)
    assertEquals(listOf("ready", "done", "todo", "scheduled"), seen.map { JSONObject(it.second).getString("status") })
  }

  @Test fun completingAReadyCardIsOneMove() {
    api().complete(card("t_1", KanbanStatus.BLOCKED), "Not needed any more")
    assertEquals(1, seen.size)
  }

  @Test fun answerCommentsThenResumes() {
    api().answer("t_1", "Both languages")
    val c = calls()
    assertEquals("POST /tasks/t_1/comments", c[0].first)
    assertEquals(KanbanApi.AUTHOR, JSONObject(c[0].second).getString("author"))
    assertEquals("ready", JSONObject(c[1].second).getString("status"))
  }

  @Test fun refusalCarriesTheServerReason() {
    refuseDone = true
    try {
      api().complete(card("t_1", KanbanStatus.READY), "x")
      fail("expected a refusal")
    } catch (e: ApiException) {
      assertEquals(409, e.code)
      assertTrue(e.message!!.contains("unsatisfied parent dependencies"))
    }
  }

  @Test fun unassigningAParkedOrBlockedCardOnlyClearsTheBot() {
    api().assign(card("t_1", KanbanStatus.SCHEDULED), null)
    api().assign(card("t_1", KanbanStatus.BLOCKED), null)
    assertEquals(2, seen.size)
    seen.forEach { assertEquals("", JSONObject(it.second).getString("assignee")) }
  }

  @Test fun unassigningAQueuedCardParksItFirst() {
    // Unassigned and ready, a card runs as kanban.default_assignee on servers that set one; a todo one
    // becomes ready when its parents finish. The user's own card is parked before the bot is cleared.
    for (status in listOf(KanbanStatus.READY, KanbanStatus.TODO, KanbanStatus.TRIAGE)) {
      seen.clear()
      api().assign(card("t_1", status), null)
      val c = calls()
      assertEquals(2, c.size)
      assertEquals("scheduled", JSONObject(c[0].second).getString("status"))
      assertEquals("", JSONObject(c[1].second).getString("assignee"))
    }
  }

  @Test fun givingAQueuedCardABotDoesNotParkIt() {
    api().assign(card("t_1", KanbanStatus.READY, assignee = null), "writer")
    assertEquals("writer", JSONObject(seen.single().second).getString("assignee"))
  }
}
