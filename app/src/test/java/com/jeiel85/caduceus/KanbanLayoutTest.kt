package com.jeiel85.caduceus

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.jeiel85.caduceus.data.model.KanbanBoard
import com.jeiel85.caduceus.data.model.KanbanStatus
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.ui.kanban.KanbanScreen
import com.jeiel85.caduceus.ui.kanban.KanbanState
import com.jeiel85.caduceus.ui.kanban.TaskGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Where the Tasks tab puts things (docs/DESIGN.md §3.9): chips across the whole width, an empty group's words in the middle. */
@RunWith(RobolectricTestRunner::class)
class KanbanLayoutTest {
  @get:Rule val rule = createComposeRule()

  private fun show(tasks: List<KanbanTask>) {
    rule.setContent {
      Box(Modifier.size(360.dp, 600.dp).testTag("page")) {
        KanbanScreen(
          KanbanState(board = KanbanBoard(tasks, emptyList(), 0)), profiles = emptyList(), group = TaskGroup.NEEDS_YOU,
          onGroup = {}, onRefresh = {}, onOpen = {}, tabs = rememberPagerState { 1 }, boardView = false,
        )
      }
    }
  }

  @Test fun anEmptyGroupSaysSoInTheMiddleOfThePage() {
    // One running card: the board is not empty, "Needs you" is.
    show(listOf(KanbanTask(id = "t1", title = "Card", assignee = "ezra", status = KanbanStatus.RUNNING)))
    val page = rule.onNodeWithTag("page").getBoundsInRoot()
    val words = rule.onNodeWithText("Nothing is waiting on you.").getBoundsInRoot()
    assertEquals("centered sideways", (page.width / 2).value, ((words.left + words.right) / 2).value, 1f)
    val middle = ((words.top + words.bottom) / 2).value
    assertTrue("in the middle third, not under the chips: $middle", middle > page.height.value / 3 && middle < page.height.value * 2 / 3)
  }

  @Test fun anEmptyBoardSaysSoInTheMiddleToo() {
    show(emptyList())
    val page = rule.onNodeWithTag("page").getBoundsInRoot()
    val words = rule.onNodeWithText("No tasks yet. Give a bot something to do with New task.").getBoundsInRoot()
    assertEquals((page.width / 2).value, ((words.left + words.right) / 2).value, 1f)
  }
}
