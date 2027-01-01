package com.jeiel85.caduceus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.StoredMessage
import com.jeiel85.caduceus.data.net.ReplyFormat
import com.jeiel85.caduceus.ui.chat.ChatScreen
import com.jeiel85.caduceus.ui.chat.ChatUiState
import com.jeiel85.caduceus.ui.chat.QuoteJump
import com.jeiel85.caduceus.ui.chat.ThreadBlock
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Tapping a quote whose message is in an older page that is not loaded yet (#45). */
@RunWith(RobolectricTestRunner::class)
class QuoteSeekTest {
  @get:Rule val rule = createComposeRule()

  private val reply = ChatMessage("m1", Role.USER, "then do that", reply = ReplyQuote("the old report", fromAgent = true))
  private fun block(n: Int, text: String) =
    ThreadBlock("b$n", n.toDouble(), ThreadBlock.Kind.CHAT, "page $n", listOf(StoredMessage(Role.ASSISTANT, text, n.toDouble())))

  /** Lets the search run on: after asking for a page it waits a moment for the load to show. */
  private fun settle() = repeat(QuoteJump.MAX_PAGES + 2) { rule.mainClock.advanceTimeBy(600); rule.waitForIdle() }

  private fun show(pages: List<ThreadBlock>): () -> Int {
    var loads = 0
    var history by mutableStateOf(emptyList<ThreadBlock>())
    rule.setContent {
      ChatScreen(
        state = ChatUiState(messages = listOf(reply), connecting = false), onBack = {}, onSend = { _, _, _, _ -> }, onStop = {}, onApproval = { _, _ -> },
        history = history, hasOlder = history.size < pages.size,
        onLoadOlder = { loads++; history = listOf(pages[pages.size - 1 - history.size]) + history },
      )
    }
    return { loads }
  }

  @Test fun olderPagesAreReadUntilTheQuotedMessageShows() {
    // Oldest first: the quoted message is two pages up.
    val loads = show(listOf(block(1, "nothing"), block(2, "the old report"), block(3, "something else")))
    rule.onNodeWithText("the old report").performClick()
    settle()
    assertEquals(2, loads())
    // Scrolled up to the quoted message: it and the page after it are on screen, the reply that quoted it is below.
    rule.onNodeWithText("the old report").assertIsDisplayed()
    rule.onNodeWithText("something else").assertIsDisplayed()
    rule.onAllNodesWithText("then do that").assertCountEquals(0)
  }

  @Test fun aPageThatLandsBelowTheTappedRowIsNotSearched() {
    // The reply that quotes sits in a history block; the page read next is newer than it and holds the same words.
    val quoting = ThreadBlock("q", 5.0, ThreadBlock.Kind.CHAT, "page 5", listOf(StoredMessage(Role.USER, ReplyFormat.compose(ReplyQuote("the old report", fromAgent = true), "then do that"), 5.0)))
    var loads = 0
    var history by mutableStateOf(listOf(quoting))
    rule.setContent {
      ChatScreen(
        state = ChatUiState(connecting = false), onBack = {}, onSend = { _, _, _, _ -> }, onStop = {}, onApproval = { _, _ -> },
        history = history, hasOlder = loads == 0, onLoadOlder = { loads++; history = history + block(9, "the old report") },
      )
    }
    rule.onNodeWithText("the old report").performClick()
    settle()
    assertEquals(1, loads)
    // Not jumped to: the reply is still on screen.
    rule.onNodeWithText("then do that").assertIsDisplayed()
  }

  @Test fun aLoadThatEndsAtOnceStillEndsTheSearch() {
    // Offline: "load older" returns without anything changing on screen.
    var loads = 0
    rule.setContent {
      ChatScreen(
        state = ChatUiState(messages = listOf(reply), connecting = false), onBack = {}, onSend = { _, _, _, _ -> }, onStop = {}, onApproval = { _, _ -> },
        hasOlder = true, onLoadOlder = { loads++ },
      )
    }
    rule.onNodeWithText("the old report").performClick()
    settle()
    assertEquals(QuoteJump.MAX_PAGES, loads)
    // The search ended: the same quote can be tapped again.
    rule.onNodeWithText("the old report").performClick()
    settle()
    assertEquals(QuoteJump.MAX_PAGES * 2, loads)
  }

  @Test fun aQuoteThatIsNowhereStopsAfterAFewPages() {
    val loads = show((1..20).map { block(it, "nothing $it") })
    rule.onNodeWithText("the old report").performClick()
    settle()
    assertEquals(QuoteJump.MAX_PAGES, loads())
  }
}
