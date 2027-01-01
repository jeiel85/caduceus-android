package com.jeiel85.caduceus.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ClarifyQuestion
import com.jeiel85.caduceus.data.model.ClarifyRequest
import com.jeiel85.caduceus.ui.chat.ChatScreen
import com.jeiel85.caduceus.ui.chat.ChatUiState
import com.jeiel85.caduceus.ui.chat.ClarifyDraft
import com.jeiel85.caduceus.ui.theme.CaduceusTheme
import com.jeiel85.caduceus.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What was picked for the agent's question is still there after an approval stepped in front of it, and after the phone was turned. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class ClarifyDraftTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  @Test fun anApprovalInBetweenLosesNothing() {
    val ask = ClarifyRequest("q1", "s", listOf(ClarifyQuestion("a", "Which branch?", listOf("main", "dev"), false)))
    var state by mutableStateOf(ChatUiState(connecting = false, busy = true, clarify = ask))
    rule.mainClock.autoAdvance = false
    rule.setContent {
      CaduceusTheme(ThemeMode.DARK) {
        ChatScreen(state, onBack = {}, onSend = { _, _, _, _ -> }, onStop = {}, onApproval = { _, _ -> })
      }
    }
    fun pass() = rule.mainClock.advanceTimeBy(1500)
    pass(); rule.onNodeWithText("dev").performClick(); pass()
    state = state.copy(approval = ApprovalRequest("r1", "s", "rm x", "", listOf("once", "deny"))); pass()
    rule.onNodeWithText("dev").assertDoesNotExist()
    state = state.copy(approval = null); pass()
    rule.onNodeWithText("dev").assertIsDisplayed().assertIsSelected()
  }

  @Test fun whatIsSavedComesBack() {
    val d = ClarifyDraft().apply { picked["a"] = setOf("dev", "main"); typed["b"] = "two\nlines" }
    val back = ClarifyDraft.Saver.restore(with(ClarifyDraft.Saver) { SaverScope { true }.save(d)!! })!!
    assertEquals(setOf("dev", "main"), back.picked["a"]); assertEquals("two\nlines", back.typed["b"])
  }
}
