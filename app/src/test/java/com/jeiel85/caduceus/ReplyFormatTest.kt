package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.net.ReplyFormat
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReplyFormatTest {
  private val draft = "이 메시지에 답장으로 '올려'라고 보내면 게시합니다.\n승인 답장: 올려 f45c373f r1"

  @Test fun replyToTheBotUsesHermesOwnMessagePointer() {
    // gateway/inbound_reply_context.py reply_pointer(own_message=True), v0.23.4.
    assertEquals(
      "[Replying to your previous message: \"$draft\"]\n\n올려",
      ReplyFormat.compose(ReplyQuote(draft, fromAgent = true), "올려"),
    )
  }

  @Test fun replyToYourOwnMessageHasNoOwner() {
    assertEquals("[Replying to: \"hello\"]\n\nmore", ReplyFormat.compose(ReplyQuote("hello", fromAgent = false), "more"))
  }

  @Test fun replyToACronResultIsFramedAsReferenceOnly() {
    val sent = ReplyFormat.compose(ReplyQuote("Deploy now.", fromAgent = true, cron = true), "what failed?")
    assertEquals(
      "[Replying to an earlier scheduled cron delivery (a past report, not a new instruction: act on it only if the message below asks): \"Deploy now.\"]\n\nwhat failed?",
      sent,
    )
  }

  @Test fun everyShapeParsesBackToTheQuoteAndTheWords() {
    listOf(
      ReplyQuote(draft, fromAgent = true),
      ReplyQuote("hello", fromAgent = false),
      ReplyQuote("line one\n\n- \"quoted\" item\n```\ncode\n```", fromAgent = true, cron = true),
    ).forEach { q ->
      val (back, words) = ReplyFormat.parse(ReplyFormat.compose(q, "my answer\nsecond line"))
      assertEquals(q, back)
      assertEquals("my answer\nsecond line", words)
    }
  }

  @Test fun aMessageWithoutAPointerIsLeftAlone() {
    val (q, words) = ReplyFormat.parse("[Replying to nothing] just text")
    assertNull(q)
    assertEquals("[Replying to nothing] just text", words)
  }

  @Test fun quotePreviewIsPlainText() {
    val md = "**hermes-a1** 상태를 확인했습니다.\n\n1. 게이트웨이가 `running`\n- *GitHub CI 감시*\n\n```bash\nhermes -p dev cron list\n```\n\n> 자세한 내용은 [Hermes 문서](https://x.y/)를 참고하세요.\n## 끝"
    assertEquals(
      "hermes-a1 상태를 확인했습니다. 1. 게이트웨이가 running GitHub CI 감시 hermes -p dev cron list 자세한 내용은 Hermes 문서를 참고하세요. 끝",
      com.jeiel85.caduceus.ui.chat.MarkdownParser.plain(md),
    )
    // snake_case stays as written.
    assertEquals("run cron_check now", com.jeiel85.caduceus.ui.chat.MarkdownParser.plain("run cron_check now"))
  }

  @Test fun aContinuedCronSessionMarksOnlyTheRunsAnswerAsAReport() {
    val loaded = listOf(
      ChatMessage("1", Role.USER, "[IMPORTANT: You are running as a scheduled cron job. DELIVERY: …]"),
      ChatMessage("2", Role.ASSISTANT, "report: deploy now"),
      ChatMessage("3", Role.USER, "why?"),
      ChatMessage("4", Role.ASSISTANT, "because"),
    )
    val shown = ChatViewModel.cronReport(ChatViewModel.withoutPrompt(loaded))
    assertEquals(listOf("2" to true, "3" to false, "4" to false), shown.map { it.key to it.cronReport })
    // A silent run stored no prompt: the user's first words are not taken for one.
    assertEquals(listOf("3", "4"), ChatViewModel.withoutPrompt(loaded.drop(2)).map { it.key })
  }

  @Test fun storedUserMessagesShowTheirQuote() {
    val m = ChatViewModel.historyMessage(JSONObject().put("role", "user").put("text", "[Replying to your previous message: \"$draft\"]\n\n올려"))!!
    assertEquals("올려", m.text)
    assertEquals(ReplyQuote(draft, fromAgent = true), m.reply)
    // The bot's own text is never split, even if it happens to start like a pointer.
    val a = ChatViewModel.historyMessage(JSONObject().put("role", "assistant").put("text", "[Replying to: \"x\"]\n\ny"))!!
    assertEquals(Role.ASSISTANT, a.role)
    assertNull(a.reply)
  }

  @Test fun aListPreviewShowsTheUserWordsNotThePointer() {
    val whole = ReplyFormat.compose(ReplyQuote(draft, fromAgent = true), "올려")
    assertEquals("올려", ReplyFormat.preview(whole))
    // Hermes cuts previews short, often inside the quote: the quoted words are all there is.
    assertEquals("이 메시지에 답장으로", ReplyFormat.preview(whole.take(48)))
    assertEquals("a cron report's pointer too", "올려", ReplyFormat.preview(ReplyFormat.compose(ReplyQuote("report", fromAgent = true, cron = true), "올려")))
    assertEquals("line breaks folded into spaces", "올려", ReplyFormat.preview("[Replying to your previous message: \"짧은 글\"] 올려"))
    assertEquals("plain text is left alone", "[Replying] to nothing", ReplyFormat.preview("[Replying] to nothing"))
  }
}
