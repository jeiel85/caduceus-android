package com.jeiel85.caduceus.chat

import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.ui.chat.ApprovalLine
import com.jeiel85.caduceus.ui.chat.ChatUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tools can run side by side, so a second approval can come before the first is answered. Up to 0.19.1 it replaced the first, which then waited unseen. */
class ApprovalLineTest {
  private fun req(id: String, command: String = id) = ApprovalRequest(id, "s", command, "", listOf("once", "deny"))
  private fun line(vararg ids: String) = ids.fold(ChatUiState()) { s, id -> ApprovalLine.joined(s, req(id)) }
  private fun ids(s: ChatUiState) = ApprovalLine.all(s).map { it.requestId }

  @Test fun theFirstStaysAndTheNextWaitsBehindIt() {
    val s = line("a", "b", "c")
    assertEquals("a", s.approval?.requestId); assertEquals(listOf("b", "c"), s.approvalsBehind.map { it.requestId })
  }

  @Test fun answeredOnesMakeRoomInOrder() {
    val s = ApprovalLine.without(line("a", "b", "c"), "a")
    assertEquals(listOf("b", "c"), ids(s)); assertEquals("b", s.approval?.requestId)
    assertEquals("one behind can go first (answered from its notification)", listOf("a", "c"), ids(ApprovalLine.without(line("a", "b", "c"), "b")))
    assertNull(ApprovalLine.without(line("a"), "a").approval)
  }

  @Test fun onlyAWaitingRequestTakesAnAnswer() {
    val s = ApprovalLine.without(line("a", "b"), "a")
    assertEquals(listOf(false, true), listOf("a", "b").map { ApprovalLine.has(s, it) })
  }

  @Test fun aRepeatedRequestKeepsItsPlace() {
    val s = ApprovalLine.joined(ApprovalLine.joined(line("a", "b"), req("b", "new words")), req("a", "first again"))
    assertEquals(listOf("a", "b"), ids(s)); assertEquals(listOf("first again", "new words"), ApprovalLine.all(s).map { it.command })
  }

  @Test fun afterAReconnectOnlyWhatTheServerStillAsksIsLeft() {
    assertEquals(listOf("b"), ids(ApprovalLine.kept(line("a", "b", "c")) { it == "b" }))
    assertNull(ApprovalLine.kept(line("a", "b")) { false }.approval)
  }
}
