package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.RpcEvent
import com.jeiel85.caduceus.ui.chat.LiveSessions
import kotlinx.coroutines.CompletableDeferred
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
    assertTrue(LiveSessions.closeAfterTurn("s-idle", null, link, 60_000) { closes++ })
    assertEquals(1, closes)
  }

  @Test fun runningTurnIsLetFinishBeforeClosing() = runTest {
    val tracker = LiveSessions.track("s-run", events, backgroundScope)
    events.emit(ev("message.start", "s-run"))
    val job = async { LiveSessions.closeAfterTurn("s-run", null, link, 60_000) { closes++ } }
    runCurrent()
    // Another session's end and this one's progress do not count.
    events.emit(ev("message.complete", "other"))
    events.emit(ev("tool.complete", "s-run"))
    runCurrent()
    assertEquals(0, closes)
    events.emit(ev("message.complete", "s-run"))
    assertTrue(job.await())
    assertEquals(1, closes)
    tracker.cancel()
  }

  /** Codex review on PR 90: an end that comes while the chat is being left must not be lost. */
  @Test fun turnEndBeforeTheCloserWaitsIsNotMissed() = runTest {
    val tracker = LiveSessions.track("s-gap", events, backgroundScope)
    LiveSessions.turn("s-gap").value = true // a message was just sent
    // The reply ends before the closer starts to wait: the tracker, subscribed since the chat opened, saw it.
    events.emit(ev("message.complete", "s-gap"))
    assertTrue(LiveSessions.closeAfterTurn("s-gap", null, link, 60_000) { closes++ })
    assertEquals(1, closes)
    tracker.cancel()
  }

  @Test fun droppedLinkLeavesTheTurnToTheGateway() = runTest {
    LiveSessions.turn("s-drop").value = true
    val job = async { LiveSessions.closeAfterTurn("s-drop", null, link, 60_000) { closes++ } }
    runCurrent()
    link.value = HermesSocket.State.CLOSED
    assertFalse(job.await())
    assertEquals(0, closes)
  }

  @Test fun turnOutlastingTheWaitIsNotClosed() = runTest {
    LiveSessions.turn("s-long").value = true
    val job = async { LiveSessions.closeAfterTurn("s-long", null, link, 1_000) { closes++ } }
    advanceTimeBy(1_001)
    assertFalse(job.await())
    assertEquals(0, closes)
  }

  @Test fun sessionReopenedMeanwhileStaysOpen() = runTest {
    LiveSessions.turn("s-again").value = true
    val job = async { LiveSessions.closeAfterTurn("s-again", "stored-again", link, 60_000) { closes++ } }
    runCurrent()
    LiveSessions.hold("s-again") // the conversation was opened again and resumed the same live session
    try {
      LiveSessions.turn("s-again").value = false
      assertFalse(job.await())
      assertEquals(0, closes)
    } finally {
      LiveSessions.release("s-again")
    }
    assertFalse(LiveSessions.held("s-again"))
  }

  /** Codex review on PR 90: a reopen whose resume is still on its way keeps the session too. */
  @Test fun resumeInFlightKeepsTheSession() = runTest {
    LiveSessions.turn("s-resume").value = true
    val answer = CompletableDeferred<String>()
    val reopen = async { LiveSessions.open("stored-resume", call = { answer.await() }) { sid -> LiveSessions.hold(sid) } }
    runCurrent()
    val job = async { LiveSessions.closeAfterTurn("s-resume", "stored-resume", link, 60_000) { closes++ } }
    runCurrent()
    LiveSessions.turn("s-resume").value = false // the turn ends while the resume waits for its answer
    runCurrent()
    answer.complete("s-resume")
    assertFalse(job.await())
    assertEquals("s-resume", reopen.await())
    assertEquals(0, closes)
    assertTrue(LiveSessions.held("s-resume"))
    LiveSessions.release("s-resume")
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
