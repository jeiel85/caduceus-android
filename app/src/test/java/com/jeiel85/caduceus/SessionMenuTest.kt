package com.jeiel85.caduceus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.ui.SessionsState
import com.jeiel85.caduceus.ui.home.SessionsScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Pin and archive in the session list (docs/DECISIONS.md D-028). */
@RunWith(RobolectricTestRunner::class)
class SessionMenuTest {
  @get:Rule val rule = createComposeRule()

  private val asked = mutableListOf<String>()

  private fun show(state: SessionsState) {
    var st by mutableStateOf(state)
    rule.setContent {
      SessionsScreen(
        st, emptyList(), emptyList(), byBot = false, onByBot = {}, onOpenBot = {}, onQuery = {}, onRefresh = {}, onOpen = {},
        onRename = { _, _ -> }, onDelete = {},
        onPin = { s, on -> asked += "pin ${s.id} $on" }, onArchive = { s, on -> asked += "archive ${s.id} $on" },
        onArchivedView = { asked += "view $it"; st = st.copy(archived = it, items = emptyList()) },
      )
    }
  }

  private fun openMenu() = rule.onAllNodesWithContentDescription("More")[0].performClick()

  @Test fun aSessionCanBePinnedAndArchivedFromItsMenu() {
    show(SessionsState(items = listOf(SessionSummary("s1", "Plan", "", 1.0, 2, "tui"))))
    openMenu()
    rule.onNodeWithText("Pin").performClick()
    openMenu()
    rule.onNodeWithText("Archive").performClick()
    assertEquals(listOf("pin s1 true", "archive s1 true"), asked)
  }

  @Test fun aPinnedSessionOffersToUnpin() {
    show(SessionsState(items = listOf(SessionSummary("s1", "Plan", "", 1.0, 2, "tui", pinned = true))))
    openMenu()
    rule.onNodeWithText("Unpin").performClick()
    assertEquals(listOf("pin s1 false"), asked)
  }

  @Test fun theArchiveListsWhatWasPutAwayAndLeadsBack() {
    show(SessionsState(items = listOf(SessionSummary("s1", "Plan", "", 1.0, 2, "tui"))))
    rule.onNodeWithText("Archived chats").performClick()
    assertEquals(listOf("view true"), asked)
    // Nothing archived: said so, with the way back in place of the bot list's button.
    rule.onNodeWithText("No archived chats.").assertExists()
    rule.onAllNodesWithText("Archived chats").assertCountEquals(0)
    rule.onNodeWithText("Back to the list").performClick()
    assertEquals(listOf("view true", "view false"), asked)
  }

  @Test fun anArchivedSessionCanOnlyBeMovedBack() {
    show(SessionsState(archived = true, items = listOf(SessionSummary("a1", "Old", "", 1.0, 2, "tui", archived = true))))
    openMenu()
    rule.onAllNodesWithText("Pin").assertCountEquals(0)
    rule.onNodeWithText("Move back to the list").performClick()
    assertEquals(listOf("archive a1 false"), asked)
  }
}
