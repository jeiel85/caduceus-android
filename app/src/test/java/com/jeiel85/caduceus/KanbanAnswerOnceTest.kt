package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.KanbanApi
import com.jeiel85.caduceus.data.net.TokenSource
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * "Reply" from a notification (D-022) can run late (it waits for a network) and is retried after a
 * failure, so it decides from the card as the server has it now (Codex review, PR #54): resume only a
 * card still blocked on the question the notification showed, and never post the same answer twice.
 */
@RunWith(RobolectricTestRunner::class)
class KanbanAnswerOnceTest {
  private lateinit var server: MockWebServer
  private val writes = mutableListOf<String>()

  @Volatile private var status = "blocked"
  @Volatile private var summary = "Korean only, or English too?"
  /** (author, body, created_at) of the card's comments. */
  @Volatile private var comments = listOf<Triple<String, String, Long>>()
  /** When the card last blocked. */
  @Volatile private var blockedAt = 1_000L

  private fun json(body: String) = MockResponse().addHeader("Content-Type", "application/json").setBody(body)

  @Before fun setUp() {
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath
        val task = JSONObject().put("id", "t_1").put("title", "Notes").put("status", status).put("assignee", "writer")
          .put("block_kind", "needs_input").put("latest_summary", summary)
        return when {
          request.method == "GET" && path == "/api/plugins/kanban/tasks/t_1" -> json(
            JSONObject().put("task", task)
              .put("comments", JSONArray(comments.mapIndexed { i, c -> JSONObject().put("id", i + 1).put("author", c.first).put("body", c.second).put("created_at", c.third) }))
              .put("events", JSONArray().put(JSONObject().put("id", 1).put("kind", "created").put("created_at", 10)).put(JSONObject().put("id", 2).put("kind", "blocked").put("created_at", blockedAt)))
              .put("runs", JSONArray()).put("links", JSONObject().put("parents", JSONArray()).put("children", JSONArray()))
              .toString(),
          )
          request.method == "POST" && path.endsWith("/comments") -> { writes += "comment:" + JSONObject(request.body.readUtf8()).getString("body"); json("""{"ok":true}""") }
          request.method == "PATCH" -> { writes += "status:" + JSONObject(request.body.readUtf8()).getString("status"); json(JSONObject().put("task", task.put("status", "ready")).toString()) }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
  }

  @After fun tearDown() = server.shutdown()

  private fun api() = KanbanApi(HermesApi(OkHttpClient(), server.url("/"), object : TokenSource { override fun token() = "t"; override fun invalidate() = Unit }))
  private val question get() = KanbanApi.questionKey("Korean only, or English too?")

  @Test fun aCardStillAskingGetsTheAnswerAndResumes() {
    assertEquals(KanbanApi.Answered.SENT, api().answerOnce("t_1", " Both ", question))
    assertEquals(listOf("comment:Both", "status:ready"), writes)
  }

  @Test fun aRetryAfterTheCommentWentThroughDoesNotPostItAgain() {
    comments = listOf(Triple(KanbanApi.AUTHOR, "Both", 1_050L))
    assertEquals(KanbanApi.Answered.SENT, api().answerOnce("t_1", "Both", question))
    assertEquals(listOf("status:ready"), writes)
  }

  @Test fun aRetryAfterTheCardResumedChangesNothing() {
    status = "running"
    comments = listOf(Triple(KanbanApi.AUTHOR, "Both", 1_050L))
    assertEquals(KanbanApi.Answered.ALREADY_SENT, api().answerOnce("t_1", "Both", question))
    assertEquals(emptyList<String>(), writes)
  }

  @Test fun aCardThatMovedOnIsNotResumed() {
    for (s in listOf("done", "running", "ready")) {
      status = s
      assertEquals(s, KanbanApi.Answered.MOVED_ON, api().answerOnce("t_1", "Both", question))
    }
    assertEquals("a finished or running card is not sent back to ready", emptyList<String>(), writes)
  }

  @Test fun aNewQuestionIsNotTheOneTheNotificationShowed() {
    summary = "And which tone?"
    assertEquals(KanbanApi.Answered.MOVED_ON, api().answerOnce("t_1", "Both", question))
    assertEquals(emptyList<String>(), writes)
  }

  @Test fun theSameWordsAnsweringAnEarlierQuestionDoNotCount() {
    // "Yes" answered the previous question, before this block: this answer is posted again.
    comments = listOf(Triple(KanbanApi.AUTHOR, "Yes", 900L))
    assertEquals(KanbanApi.Answered.SENT, api().answerOnce("t_1", "Yes", question))
    assertEquals(listOf("comment:Yes", "status:ready"), writes)
  }
}
