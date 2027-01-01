package com.jeiel85.caduceus.staff

import androidx.test.core.app.ApplicationProvider
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.ToolCall
import com.jeiel85.caduceus.ui.chat.ChatUiState
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Moods
import com.jeiel85.caduceus.ui.staff.StaffLatch
import com.jeiel85.caduceus.ui.staff.StaffPose
import com.jeiel85.caduceus.ui.staff.StaffStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The staff only acts out what the server said, comes to rest, and never keeps the app from starting. */
@RunWith(RobolectricTestRunner::class)
class StaffMotionTest {
  private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
  private val poses = StaffPose.all(context.assets)
  private val server = ServerConfig("s", "Home", "https://home.example.ts.net", "me")

  @Test fun aConversationsGestures() {
    fun mood(s: ChatUiState) = Moods.of(s).mood
    fun writing(text: String, vararg tools: ToolCall) = ChatUiState(connecting = false, busy = true, messages = listOf(ChatMessage("a", Role.ASSISTANT, text, tools = tools.toList(), streaming = true)))
    val ask = ApprovalRequest("r", "s", "reboot", "", listOf("once", "deny"))
    assertEquals(Mood.LINK, mood(ChatUiState()))
    assertEquals(Mood.REST, mood(ChatUiState(connecting = false)))
    assertEquals(Mood.THINK, mood(ChatUiState(connecting = false, busy = true)))
    assertEquals(Mood.WRITE, mood(writing("Hello")))
    assertEquals("a tool that runs counts more than words already there", Mood.WORK, mood(writing("Hello", ToolCall("t", "terminal", "ls", done = false))))
    assertEquals(Mood.WRITE, mood(writing("Hello", ToolCall("t", "terminal", "ls", done = true))))
    assertEquals(Mood.ASK, mood(writing("Hello").copy(approval = ask)))
    assertEquals("an answer that failed is not a lost link", Mood.REST, mood(ChatUiState(connecting = false, error = "rate limited")))
    assertEquals(Mood.LOST, mood(ChatUiState(connecting = false, error = "x", errorCode = "ws_auth")))
    assertEquals("refused, not cut off", Mood.UNKNOWN, mood(ChatUiState(connecting = false, error = "x", errorCode = ChatViewModel.KANBAN_OWNED)))
    assertEquals("a dropped link says more than what was last heard over it", Mood.LOST, mood(ChatUiState(connecting = false, reconnecting = true, approval = ask)))
  }

  @Test fun theServersGesturesAreNotGuessed() {
    assertEquals(Mood.UNKNOWN, Moods.of(LinkState.Idle, null, 0).mood)
    assertEquals(Mood.UNKNOWN, Moods.of(LinkState.Online(server, "0.23.6"), null, 0).mood)
    assertEquals(Mood.REST, Moods.of(LinkState.Online(server, "0.23.6"), true, 0).mood)
    assertEquals(Mood.WORK, Moods.of(LinkState.Online(server, "0.23.6"), true, 2).mood)
    assertEquals(Mood.LOST, Moods.of(LinkState.Online(server, "0.23.6"), false, 2).mood)
    assertEquals(Mood.LOST, Moods.of(LinkState.Failed(server, "x"), true, 1).mood)
    val lit = listOf("ssh", "http", "auth", "status").map { Moods.of(LinkState.Connecting(it), null, 0).lit }
    assertEquals("the light only climbs", lit.sorted().distinct(), lit)
  }

  @Test fun everyMoodHasItsPoseAndNoNumberRunsAway() {
    val stage = StaffStage(poses)
    Mood.entries.forEach { m ->
      assertTrue(m.name, m.pose in poses)
      stage.state = AgentState(m, .5f)
      repeat(200) {
        val f = stage.step(1 / 30f)
        listOf(f.time, f.power, f.orb, f.lit, f.breath, f.coil, f.spread, f.loose, f.turn, f.flow, f.packets, f.gate, f.wing, f.beat, f.scatter, f.veil).forEach { assertTrue("$m $it", it.isFinite()) }
      }
    }
  }

  @Test fun itComesToRestSoThatNothingIsDrawn() {
    for (m in listOf(Mood.REST, Mood.LOST, Mood.UNKNOWN, Mood.ASK)) {
      val stage = StaffStage(poses); stage.settle(AgentState(m))
      repeat(30 * 40) { stage.step(1 / 30f) }
      assertFalse("$m still moves after 40 s", stage.frame.moving)
    }
    val busy = StaffStage(poses); busy.settle(AgentState(Mood.WORK)); repeat(30 * 40) { busy.step(1 / 30f) }
    assertTrue(busy.frame.moving)
  }

  @Test fun withAnimationsOffOnlyTheGestureChanges() {
    val stage = StaffStage(poses); stage.calm = true; stage.settle(AgentState(Mood.WORK))
    assertFalse(stage.step(1 / 30f).moving)
    stage.state = AgentState(Mood.ASK); repeat(200) { stage.step(1 / 30f) }
    assertEquals(poses.getValue("ask").gate, stage.frame.gate, .01f); assertFalse(stage.frame.moving)
  }

  @Test fun askingStandsStillOnTheGate() {
    val stage = StaffStage(poses); stage.settle(AgentState(Mood.WORK)); repeat(90) { stage.step(1 / 30f) }
    stage.state = AgentState(Mood.ASK); repeat(150) { stage.step(1 / 30f) }
    val turn = stage.frame.turn; val flow = stage.frame.flow
    repeat(60) { stage.step(1 / 30f) }
    assertEquals(turn, stage.frame.turn, .002f); assertEquals(flow, stage.frame.flow, .01f)
  }

  /** Two starts that died inside the graphics driver: the still picture is used for a week, and again tried after it or with a new build. */
  @Test fun aDriverThatKillsTheAppIsNotTriedAThirdTime() {
    val t = 1_000_000_000_000L
    fun start(build: String = "41/a") = StaffLatch(context, build)
    assertTrue(start().tryOnce(t)); assertTrue(start().tryOnce(t + 1000))
    assertFalse(start().tryOnce(t + 2000))
    assertTrue("a new build starts afresh", start("42/a").tryOnce(t + 3000))
    val ok = start("42/a"); assertTrue(ok.tryOnce(t + 4000)); ok.done()
    assertTrue(start("42/a").tryOnce(t + 5000)); assertTrue(start("42/a").tryOnce(t + 6000)); assertFalse(start("42/a").tryOnce(t + 7000))
    assertTrue("after a week", start("42/a").tryOnce(t + 7000 + StaffLatch.KEEP_MS + 1))
  }
}
