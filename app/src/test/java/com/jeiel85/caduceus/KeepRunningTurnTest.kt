package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.RpcEvent
import com.jeiel85.caduceus.ui.chat.LiveSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Leaving a chat while the bot works must not close its session mid-turn (D-031): on hermes-a1 on
 * 2026-12-05 each message sent and then left was cut off by `session.close` and never answered.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class KeepRunningTurnTest {
  private val events = MutableSharedFlow<RpcEvent>(extraBufferCapacity = 16)
  private val link = MutableStateFlow(HermesSocket.State.READY)
  private var closes = 0

  private fun ev(type: String, sid: String) = RpcEvent(type, sid, JSONObject())

  @Test fun idleSessionClosesAtOnce() = runTest {
    assertTrue(LiveSessions.closeAfterTurn("s-idle", running = false, events, link, 60_000) { closes++ })
    assertEquals(1, closes)
  }

  @Test fun runningTurnIsLetFinishBeforeClosing() = runTest {
    val job = async { LiveSessions.closeAfterTurn("s-run", running = true, events, link, 60_000) { closes++ } }
    runCurrent()
    // Another session's end and this one's progress do not count.
    events.emit(ev("message.complete", "other"))
    events.emit(ev("tool.complete", "s-run"))
    runCurrent()
    assertEquals(0, closes)
    events.emit(ev("message.complete", "s-run"))
    assertTrue(job.await())
    assertEquals(1, closes)
  }

  @Test fun droppedLinkLeavesTheTurnToTheGateway() = runTest {
    val job = async { LiveSessions.closeAfterTurn("s-drop", running = true, events, link, 60_000) { closes++ } }
    runCurrent()
    link.value = HermesSocket.State.CLOSED
    assertFalse(job.await())
    assertEquals(0, closes)
  }

  @Test fun turnOutlastingTheWaitIsNotClosed() = runTest {
    val job = async { LiveSessions.closeAfterTurn("s-long", running = true, events, link, 1_000) { closes++ } }
    advanceTimeBy(1_001)
    assertFalse(job.await())
    assertEquals(0, closes)
  }

  @Test fun sessionReopenedMeanwhileStaysOpen() = runTest {
    val job = async { LiveSessions.closeAfterTurn("s-again", running = true, events, link, 60_000) { closes++ } }
    runCurrent()
    LiveSessions.hold("s-again") // the conversation was opened again and resumed the same live session
    try {
      events.emit(ev("message.complete", "s-again"))
      assertFalse(job.await())
      assertEquals(0, closes)
    } finally {
      LiveSessions.release("s-again")
    }
    assertFalse(LiveSessions.held("s-again"))
  }

  @Test fun holdsAreCounted() {
    LiveSessions.hold("s-two")
    LiveSessions.hold("s-two")
    LiveSessions.release("s-two")
    assertTrue(LiveSessions.held("s-two"))
    LiveSessions.release("s-two")
    assertFalse(LiveSessions.held("s-two"))
    LiveSessions.release("s-two") // an extra release is harmless
    assertFalse(LiveSessions.held("s-two"))
  }
}
