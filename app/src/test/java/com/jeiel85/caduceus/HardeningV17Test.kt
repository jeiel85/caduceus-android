package com.jeiel85.caduceus

import android.net.Uri
import com.jeiel85.caduceus.data.CheckProbe
import com.jeiel85.caduceus.data.CheckStep
import com.jeiel85.caduceus.data.ConnectionChecker
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.ui.KeptBotRows
import com.jeiel85.caduceus.ui.SessionsState
import com.jeiel85.caduceus.ui.chat.BotRow
import com.jeiel85.caduceus.ui.chat.ModelConfirm
import com.jeiel85.caduceus.ui.chat.ModelPick
import com.jeiel85.caduceus.ui.chat.SharedContent
import com.jeiel85.caduceus.ui.pinnedFirst
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The hardening candidates of v0.17.0 (issue 76): check order, kept bot rows, pin order, shared content, model answers. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HardeningV17Test {
  private val a = ServerConfig(id = "a", name = "A", baseUrl = "https://a", username = "u")
  private val b = ServerConfig(id = "b", name = "B", baseUrl = "https://b", username = "u")
  private val home = ServerConfig(id = "home", name = "Home", baseUrl = "https://h", username = "u")

  /** A checker whose probes wait until the test lets each one end. */
  private inner class Rig(scope: TestScope, var active: String? = "home") {
    val gates = HashMap<String, CompletableDeferred<CheckProbe>>()
    val log = mutableListOf<String>()
    val checker = ConnectionChecker(
      scope,
      active = { active },
      probe = { s ->
        log += "probe ${s.id}"
        active = s.id
        gates.getOrPut(s.id) { CompletableDeferred() }.await()
      },
      goBack = { id -> log += "back $id"; active = id },
    )
    fun end(s: ServerConfig, link: LinkState = LinkState.Online(s, "0.23.4")) {
      gates.getOrPut(s.id) { CompletableDeferred() }.complete(CheckProbe(link, apiMs = 12))
    }
  }

  @Test fun aFinishedCheckShowsItsStepsAndTheServerInUseComesBack() = runTest {
    val rig = Rig(this)
    rig.checker.start(a)
    runCurrent()
    assertTrue(rig.checker.check.value!!.running)
    rig.end(a)
    runCurrent()
    val shown = rig.checker.check.value!!
    assertFalse(shown.running)
    assertEquals("a", shown.serverId)
    assertEquals(listOf(true, true, true, true), shown.steps.map { it.ok })
    assertEquals("12 ms", shown.steps.first { it.stage == CheckStep.Stage.API }.detail)
    assertEquals(listOf("probe a", "back home"), rig.log)
    assertEquals("home", rig.active)
  }

  @Test fun aCheckOfTheServerInUseStaysOnIt() = runTest {
    val rig = Rig(this, active = "a")
    rig.checker.start(a)
    rig.end(a)
    runCurrent()
    assertEquals(listOf("probe a"), rig.log)
  }

  @Test fun aClosedCheckThatEndsLaterLeavesTheNewCheckAlone() = runTest {
    val rig = Rig(this)
    rig.checker.start(a)
    runCurrent()
    rig.checker.dismiss()
    rig.checker.start(b)
    runCurrent()
    // B waits for A's connect to end: two connects at once would finish on either server.
    assertEquals(listOf("probe a"), rig.log)
    rig.end(a, LinkState.Failed(a, "refused"))
    runCurrent()
    val still = rig.checker.check.value!!
    assertEquals("b", still.serverId)
    assertTrue("A's end neither closes nor fills B's dialog", still.running && still.steps.isEmpty())
    assertEquals("no trip home between two checks", listOf("probe a", "probe b"), rig.log)
    rig.end(b)
    runCurrent()
    assertEquals(listOf(true, true, true, true), rig.checker.check.value!!.steps.map { it.ok })
    assertEquals(listOf("probe a", "probe b", "back home"), rig.log)
  }

  @Test fun aClosedCheckStillGoesBackAndShowsNothing() = runTest {
    val rig = Rig(this)
    rig.checker.start(a)
    runCurrent()
    rig.checker.dismiss()
    rig.end(a)
    runCurrent()
    assertNull(rig.checker.check.value)
    assertEquals(listOf("probe a", "back home"), rig.log)
  }

  @Test fun aServerPickedDuringACheckIsNotLeftAgain() = runTest {
    val rig = Rig(this)
    rig.checker.start(a)
    runCurrent()
    rig.checker.dismiss()
    // The user connects to another server from the settings while the closed check still runs.
    rig.checker.stay()
    rig.active = "b"
    rig.end(a)
    runCurrent()
    assertEquals(listOf("probe a"), rig.log)
    // The next row of checks starts from the server in use then.
    rig.active = "b"
    rig.gates.clear()
    rig.checker.start(a)
    rig.end(a)
    runCurrent()
    assertEquals(listOf("probe a", "probe a", "back b"), rig.log)
  }

  @Test fun theSameServerCheckedAgainIsNotOverwrittenByTheOlderRun() = runTest {
    // Each run of the probe waits on its own gate.
    val runs = listOf(CompletableDeferred<CheckProbe>(), CompletableDeferred())
    var probes = 0
    val checker = ConnectionChecker(this, active = { "a" }, probe = { runs[probes++].await() }, goBack = {})
    checker.start(a)
    runCurrent()
    checker.dismiss()
    checker.start(a)
    runCurrent()
    runs[0].complete(CheckProbe(LinkState.Failed(a, "refused")))
    runCurrent()
    // The older run ended; the newer one has started its own probe and is the one on screen.
    assertEquals(2, probes)
    assertTrue(checker.check.value!!.running)
    runs[1].complete(CheckProbe(LinkState.Online(a, "0.23.4"), apiMs = 5))
    runCurrent()
    assertNull("the newer run's result is shown, not the older failure", checker.check.value!!.failure)
    assertEquals(listOf(true, true, true, true), checker.check.value!!.steps.map { it.ok })
  }

  @Test fun aProbeThatThrowsIsAFailedCheckNotAStuckOne() = runTest {
    val checker = ConnectionChecker(this, active = { null }, probe = { error("boom") }, goBack = {})
    checker.start(a)
    runCurrent()
    val shown = checker.check.value!!
    assertFalse(shown.running)
    assertEquals("boom", shown.failure?.message)
  }

  private fun row(name: String) = BotRow(Profile(name, "", "", false, true, 0, ""), "hi", 1.0, 0)
  private val recent = SessionsState(items = listOf(SessionSummary("s1", "Plan", "", 1.0, 2, "tui")))

  @Test fun botRowsStayWhileTheArchiveOrASearchIsShownAndComeBackAfterIt() {
    val kept = KeptBotRows()
    assertEquals(listOf(row("mail")), kept.rows("srv", recent) { listOf(row("mail")) })
    val stale = { listOf(row("from-archive")) }
    assertEquals(listOf(row("mail")), kept.rows("srv", recent.copy(archived = true), stale))
    assertEquals(listOf(row("mail")), kept.rows("srv", recent.copy(query = "x"), stale))
    // Leaving the archive: the list is empty while it is read again.
    assertEquals(listOf(row("mail")), kept.rows("srv", SessionsState(loading = true), stale))
    assertEquals(listOf(row("mail"), row("ops")), kept.rows("srv", recent) { listOf(row("mail"), row("ops")) })
  }

  @Test fun botRowsOfAnotherServerAreNotKept() {
    val kept = KeptBotRows()
    kept.rows("srv", recent) { listOf(row("mail")) }
    assertEquals(emptyList<BotRow>(), kept.rows("other", recent.copy(archived = true)) { listOf(row("x")) })
    assertEquals(listOf(row("ops")), kept.rows("other", SessionsState(loading = true)) { listOf(row("ops")) })
  }

  @Test fun pinnedSessionsComeFirstInTheServersOrder() {
    fun s(id: String, pinned: Boolean = false) = SessionSummary(id, id, "", 1.0, 1, "tui", pinned = pinned)
    assertEquals(listOf("c", "e", "a", "b", "d"), listOf(s("a"), s("b"), s("c", true), s("d"), s("e", true)).pinnedFirst().map { it.id })
  }

  @Test fun whatAMessageCannotTakeIsCounted() {
    val many = (1..9).map { Uri.parse("content://media/$it") }
    assertEquals(10, SharedContent.of(null, null, many, many)!!.dropped)
    assertEquals(0, SharedContent.of("t", "body", many.take(2), emptyList())!!.dropped)
  }

  @Test fun aModelPickIsReadAsAQuestionOrASwitch() {
    val ask = ModelPick.answer(JSONObject().put("confirm_required", true).put("confirm_message", "Costs more. Go on?"), "anthropic", "opus")
    assertEquals(ModelPick.Answer.Confirm(ModelConfirm("anthropic", "opus", "Costs more. Go on?")), ask)
    val done = ModelPick.answer(JSONObject().put("value", "anthropic/opus").put("warning", " applies after this turn "), "anthropic", "opus")
    assertEquals(ModelPick.Answer.Switched("anthropic/opus", "applies after this turn"), done)
    assertEquals(ModelPick.Answer.Switched("opus", ""), ModelPick.answer(JSONObject(), "anthropic", "opus"))
  }

  @Test fun theEffortTheServerNamesWins() {
    assertEquals("high", ModelPick.effortSet(JSONObject().put("value", "high"), "xhigh"))
    assertEquals("xhigh", ModelPick.effortSet(JSONObject(), "xhigh"))
    assertEquals("xhigh", ModelPick.effortSet(null, "xhigh"))
  }
}
