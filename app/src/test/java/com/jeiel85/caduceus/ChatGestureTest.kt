package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.ui.chat.JumpRow
import com.jeiel85.caduceus.ui.chat.QuoteJump
import com.jeiel85.caduceus.ui.chat.rubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGestureTest {
  private val rows = listOf(
    JumpRow(1, fromAgent = false, text = "상태 알려줘"),
    JumpRow(2, fromAgent = true, text = "모두 정상입니다."),
    JumpRow(4, fromAgent = false, text = "모두 정상입니다."),
    JumpRow(5, fromAgent = true, text = "모두 정상입니다."),
    JumpRow(6, fromAgent = false, text = "고마워"),
  )

  @Test fun findsTheLatestMatchAboveTheReply() {
    assertEquals(5, QuoteJump.find(rows, ReplyQuote("모두 정상입니다.", fromAgent = true), before = 6))
    assertEquals(2, QuoteJump.find(rows, ReplyQuote("모두 정상입니다.", fromAgent = true), before = 5))
  }

  @Test fun matchesTheAuthorToo() {
    assertEquals(4, QuoteJump.find(rows, ReplyQuote("모두 정상입니다.", fromAgent = false), before = 6))
  }

  @Test fun aQuoteCutShortStillFindsItsMessage() {
    assertEquals(1, QuoteJump.find(rows, ReplyQuote("상태", fromAgent = false), before = 6))
  }

  @Test fun notLoadedOrBelowIsNotFound() {
    assertNull(QuoteJump.find(rows, ReplyQuote("지난주 보고서", fromAgent = true), before = 99))
    assertNull(QuoteJump.find(rows, ReplyQuote("고마워", fromAgent = false), before = 6))
    assertNull(QuoteJump.find(rows, ReplyQuote("  ", fromAgent = false), before = 99))
  }

  @Test fun aQuoteFurtherUpReadsOlderPagesAFewAtMost() {
    assertEquals(QuoteJump.Step.JUMP, QuoteJump.step(found = true, hasOlder = true, pagesRead = 0))
    assertEquals(QuoteJump.Step.LOAD, QuoteJump.step(found = false, hasOlder = true, pagesRead = 0))
    assertEquals(QuoteJump.Step.LOAD, QuoteJump.step(found = false, hasOlder = true, pagesRead = QuoteJump.MAX_PAGES - 1))
    assertEquals(QuoteJump.Step.GIVE_UP, QuoteJump.step(found = false, hasOlder = true, pagesRead = QuoteJump.MAX_PAGES))
    assertEquals(QuoteJump.Step.GIVE_UP, QuoteJump.step(found = false, hasOlder = false, pagesRead = 0))
  }

  @Test fun theRowFollowsTheFingerThenResists() {
    assertEquals(0f, rubber(-10f, 64f, 96f))
    assertEquals(40f, rubber(40f, 64f, 96f))
    assertEquals(64f, rubber(64f, 64f, 96f))
    val far = rubber(200f, 64f, 96f)
    assertTrue(far > 64f && far < 96f)
    assertTrue(rubber(10_000f, 64f, 96f) < 96f)
  }
}
