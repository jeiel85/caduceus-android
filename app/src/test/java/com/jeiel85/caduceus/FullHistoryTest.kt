package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.model.StoredMessage
import com.jeiel85.caduceus.data.net.TRANSCRIPT_MAX_ROWS
import com.jeiel85.caduceus.data.net.TRANSCRIPT_PAGE
import com.jeiel85.caduceus.data.net.parseStoredMessages
import com.jeiel85.caduceus.data.net.readTranscript
import com.jeiel85.caduceus.ui.chat.BotThread
import com.jeiel85.caduceus.ui.chat.ThreadBlock
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Older sessions of a bot's conversation are shown whole (no fixed row window), cron replies included. */
@RunWith(RobolectricTestRunner::class)
class FullHistoryTest {
  /** Hermes' scheduling prompt, as hermes-a1 stores it. */
  private val PROMPT = "[IMPORTANT: You are running as a scheduled cron job. DELIVERY: …]"

  /**
   * A stored transcript as Hermes keeps it: per exchange a user message, a tool call, its result and
   * the answer (four rows, two with text), ids 1..4n.
   */
  private fun transcript(exchanges: Int): List<JSONObject> = (0 until exchanges).flatMap { e ->
    val id = e * 4L
    listOf(
      JSONObject().put("id", id + 1).put("role", "user").put("content", "질문 $e"),
      JSONObject().put("id", id + 2).put("role", "assistant").put("content", "").put("tool_calls", JSONArray().put(JSONObject().put("id", "t$e"))),
      JSONObject().put("id", id + 3).put("role", "tool").put("content", "{}"),
      JSONObject().put("id", id + 4).put("role", "assistant").put("content", "답 $e"),
    )
  }

  /** `/messages?order=latest&limit=…&offset=…` over [rows]: [offset] rows skipped from the newest end, chronological. */
  private fun server(rows: List<JSONObject>, calls: MutableList<Int>): (Int) -> String = { offset ->
    calls += offset
    val end = (rows.size - offset).coerceAtLeast(0)
    val page = rows.subList((end - TRANSCRIPT_PAGE).coerceAtLeast(0), end)
    JSONObject().put("messages", JSONArray(page)).toString()
  }

  @Test fun aLongToolHeavyTranscriptIsReadWhole() {
    // 216 rows like mvp's Telegram chat on hermes-a1: the old 40-row window showed 10 of its 108 messages.
    val calls = mutableListOf<Int>()
    val m = readTranscript(server(transcript(54), calls))
    assertEquals(108, m.size)
    assertEquals("질문 0", m.first().text)
    assertEquals("답 53", m.last().text)
    assertEquals(listOf(0, TRANSCRIPT_PAGE), calls)
  }

  @Test fun aShortTranscriptTakesOneRequest() {
    val calls = mutableListOf<Int>()
    assertEquals(4, readTranscript(server(transcript(2), calls)).size)
    assertEquals(listOf(0), calls)
  }

  @Test fun aTranscriptOfExactlyOnePageAsksOnceMore() {
    val calls = mutableListOf<Int>()
    assertEquals(TRANSCRIPT_PAGE / 2, readTranscript(server(transcript(TRANSCRIPT_PAGE / 4), calls)).size)
    assertEquals(listOf(0, TRANSCRIPT_PAGE), calls)
  }

  @Test fun aRowWrittenBetweenPagesIsKeptOnce() {
    val rows = transcript(60).toMutableList()
    val calls = mutableListOf<Int>()
    val base = server(rows, calls)
    val m = readTranscript { offset ->
      val body = base(offset)
      // A new exchange lands after the first page: the next page starts one row newer.
      if (offset == 0) rows += JSONObject().put("id", 1000L).put("role", "user").put("content", "새 질문")
      body
    }
    assertEquals(120, m.size)
    assertEquals(m.size, m.map { it.text }.distinct().size)
  }

  @Test fun readingStopsAtTheCap() {
    val calls = mutableListOf<Int>()
    val m = readTranscript(server(transcript(TRANSCRIPT_MAX_ROWS / 4 + 50), calls))
    assertEquals(TRANSCRIPT_MAX_ROWS / TRANSCRIPT_PAGE, calls.size)
    assertEquals("the newest messages are the ones kept", "답 ${TRANSCRIPT_MAX_ROWS / 4 + 49}", m.last().text)
    assertEquals(TRANSCRIPT_MAX_ROWS / 2, m.size)
  }

  @Test fun aServerThatIgnoresOffsetIsAskedTwiceAtMost() {
    val calls = mutableListOf<Int>()
    val newest = server(transcript(100), mutableListOf())
    val m = readTranscript { offset -> calls += offset; newest(0) }
    assertEquals(listOf(0, TRANSCRIPT_PAGE), calls)
    assertEquals(TRANSCRIPT_PAGE / 2, m.size)
  }

  @Test fun hiddenRowsAreLeftOutAndDisplayContentIsShown() {
    val body = """{"messages":[
      {"id":1,"role":"user","content":"[System: the stream was cut, continue]"},
      {"id":2,"role":"user","content":"<steer marker>","display_kind":"steer","display_content":"짧게 해줘"},
      {"id":3,"role":"user","content":"[System: retry]","display_kind":"hidden"},
      {"id":4,"role":"assistant","content":"네"}]}"""
    assertEquals(listOf("[System: the stream was cut, continue]", "짧게 해줘", "네"), parseStoredMessages(body).map { it.text })
  }

  private fun msg(role: Role, text: String, at: Double) = StoredMessage(role, text, at)

  @Test fun aCronRunTheUserRepliedToKeepsTheConversation() {
    val msgs = listOf(
      msg(Role.USER, "[IMPORTANT: You are running as a scheduled cron job]", 1.0),
      msg(Role.ASSISTANT, "확인 중입니다", 2.0),
      msg(Role.ASSISTANT, "CI 2건 실패", 3.0),
      msg(Role.USER, "첫 번째 다시 돌려줘", 4.0),
      msg(Role.ASSISTANT, "다시 돌렸습니다", 5.0),
      msg(Role.USER, "고마워", 6.0),
    )
    assertEquals(listOf("CI 2건 실패", "첫 번째 다시 돌려줘", "다시 돌렸습니다", "고마워"), BotThread.cronMessages(msgs).map { it.text })
    val s = SessionSummary("c", "GitHub CI 감시 · Nov 30 09:00", "", 100.0, 6, "cron", lastActiveEpochSec = 900.0)
    val b = BotThread.block(s, msgs)!!
    assertEquals("placed by its latest activity", 900.0, b.atEpochSec, 0.0)
    assertEquals("only the run's answer is framed as a report", 1, BotThread.reportCount(b))
    val rows = BotThread.arrivalRows(b)
    assertTrue(rows[0].cronReport)
    assertTrue(rows.drop(1).none { it.cronReport })
  }

  @Test fun aSilentRunTheUserRepliedToStillShowsTheReply() {
    val msgs = listOf(msg(Role.USER, PROMPT, 1.0), msg(Role.ASSISTANT, "[SILENT]", 2.0), msg(Role.USER, "왜 조용해?", 3.0), msg(Role.ASSISTANT, "변화가 없어서요", 4.0))
    assertEquals(listOf("왜 조용해?", "변화가 없어서요"), BotThread.cronMessages(msgs).map { it.text })
    assertEquals(listOf<String>(), BotThread.cronMessages(msgs.take(2)).map { it.text })
    // A run that ended silently stores nothing, not even its prompt (hermes-a1, 2026-12-04): the user's first words stay.
    assertEquals(listOf("??", "무슨 뜻인지 모르겠습니다"), BotThread.cronMessages(listOf(msg(Role.USER, "??", 3.0), msg(Role.ASSISTANT, "무슨 뜻인지 모르겠습니다", 4.0))).map { it.text })
  }

  @Test fun anUnrepliedCronRunStillShowsOnlyItsAnswer() {
    val msgs = listOf(msg(Role.USER, PROMPT, 1.0), msg(Role.ASSISTANT, "중간 보고", 2.0), msg(Role.ASSISTANT, "최종 결과", 3.0))
    assertEquals(listOf("최종 결과"), BotThread.cronMessages(msgs).map { it.text })
    val chat = ThreadBlock("s", 1.0, ThreadBlock.Kind.CHAT, "", msgs)
    assertEquals(0, BotThread.reportCount(chat))
    assertNull(BotThread.block(SessionSummary("c", "x", "", 1.0, 2, "cron"), listOf(msg(Role.USER, PROMPT, 1.0))))
  }
}
