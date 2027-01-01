package com.jeiel85.caduceus.chat

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.ui.chat.ApprovalGate
import com.jeiel85.caduceus.ui.chat.GateRules
import com.jeiel85.caduceus.ui.chat.Reach
import com.jeiel85.caduceus.ui.chat.upTo
import com.jeiel85.caduceus.ui.theme.CaduceusTheme
import com.jeiel85.caduceus.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The approval panel decides what runs on someone's server, so its behaviour is pinned here: the whole
 * command can always be read, only what the server offers can be chosen, a stray or doubled tap answers
 * nothing, and nothing can be answered while the answer would be lost.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class ApprovalGateTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  private val all = listOf("once", "session", "always", "deny")
  private val answers = mutableListOf<Pair<String, String>>()
  private var req by mutableStateOf(ApprovalRequest("r1", "s", "rm -rf /data/tmp-build", "Deletes a whole folder", all))
  private var ready by mutableStateOf(true)
  private var more by mutableStateOf(0)
  private var stops = 0

  private var width by mutableStateOf(411.dp)
  private var height by mutableStateOf(800.dp)
  private var letters by mutableStateOf(1f)

  private fun show(w: Dp = 411.dp, h: Dp = 800.dp, font: Float = 1f) {
    width = w; height = h; letters = font
    rule.mainClock.autoAdvance = false
    rule.setContent {
      CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, letters)) {
        CaduceusTheme(ThemeMode.DARK) {
          Box(Modifier.size(width, height), contentAlignment = Alignment.BottomCenter) { ApprovalGate(req, ready, more, Modifier.upTo(.94f), onStop = { stops++ }) { answers += req.requestId to it } }
        }
      }
    }
    rule.mainClock.advanceTimeByFrame()
  }

  /** Once nothing on the panel moves any more, what changed is only told to it while the looper is idle: so before the time passes, and after. */
  private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
  private fun open() { pass(GateRules.GUARD_MS + 600); pass(50) }
  private fun tag(t: String) = rule.onNodeWithTag(t)
  private fun SemanticsNodeInteraction.words() = fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }

  @Test fun theCommandIsOnScreenInFull() {
    show(); open()
    tag("command").assertIsDisplayed()
    assertEquals("rm -rf /data/tmp-build", tag("command").words())
    assertTrue("the command has room", tag("command").getBoundsInRoot().height >= 16.dp)
    rule.onNodeWithText("Deletes a whole folder").assertIsDisplayed()
    all.filter { it != "deny" }.forEach { tag("allow-$it").assertIsDisplayed().assertIsEnabled() }
    tag("deny").assertIsDisplayed().assertIsEnabled()
  }

  @Test fun aLongCommandKeepsEveryLineAndTheChoicesStayInReach() {
    val lines = (1..60).map { "step_$it --path /data/$it" }
    req = req.copy(command = lines.joinToString("\n"))
    show(); open()
    assertEquals(lines.joinToString("\n"), tag("command").words())
    rule.onNodeWithText("There is more of this command", substring = true).assertIsDisplayed()
    all.filter { it != "deny" }.forEach { tag("allow-$it").assertIsDisplayed() }
    tag("deny").assertIsDisplayed()
    // Scrolled to its end by the finger, and the panel then says so.
    repeat(40) { tag("command").performTouchInput { down(visibleCentre()); moveBy(Offset(0f, -260f)); up() }; pass(120) }
    pass(1500)
    rule.onNodeWithText("End of the command", substring = true).assertExists()
  }

  private fun androidx.compose.ui.test.TouchInjectionScope.visibleCentre() = Offset(center.x, 24f.coerceAtMost(height / 2f))

  @Test fun onASmallPhoneWithHugeLettersEverythingCanBeReached() {
    req = req.copy(command = (1..12).joinToString("\n") { "line $it of the script" })
    show(360.dp, 600.dp, 2f); open()
    assertTrue(tag("command").words().endsWith("line 12 of the script"))
    tag("below").assertIsDisplayed()
    drag("allow-once"); drag("deny"); toTheEnd()
    tag("below").assertDoesNotExist()
    tag("deny").performClick(); pass(50)
    assertEquals(listOf("r1" to "deny"), answers)
  }

  /** The finger rests before it lifts: a touch on a panel still gliding only stops it. */
  private fun push() { rule.onRoot().performTouchInput { down(Offset(center.x, height * .8f)); repeat(4) { moveBy(Offset(0f, -60f)) }; advanceEventTime(300); up() }; pass(200) }
  private fun toTheEnd() { var left = 30; while (rule.onAllNodesWithTag("below").fetchSemanticsNodes().isNotEmpty() && left-- > 0) push() }
  /** Drags the panel up until [t] can be touched. */
  private fun drag(t: String) {
    var left = 30
    while (!tag(t).isDisplayed() && left-- > 0) push()
    tag(t).assertIsDisplayed()
  }

  @Test fun onlyWhatTheServerOffersCanBeChosen() {
    req = req.copy(choices = listOf("once", "deny"))
    show(); open()
    tag("allow-once").assertIsDisplayed(); tag("deny").assertIsDisplayed()
    tag("allow-session").assertDoesNotExist(); tag("allow-always").assertDoesNotExist()
  }

  @Test fun eachChoiceSendsItsOwnWord() {
    show(); open()
    tag("allow-once").performClick(); pass(50)
    req = req.copy(requestId = "r2"); pass(50); open()
    tag("allow-session").performClick(); pass(50)
    req = req.copy(requestId = "r3"); pass(50); open()
    tag("deny").performClick(); pass(50)
    assertEquals(listOf("r1" to "once", "r2" to "session", "r3" to "deny"), answers)
  }

  @Test fun aSecondTapOnTheSameSpotNeverAllowsAlways() { show(); sameSpot() }
  @Test fun norUnderALongCommand() { req = req.copy(command = (1..60).joinToString("\n") { "step_$it" }); show(); sameSpot() }
  @Test fun norOnASmallPhoneWithTheLargestText() { show(360.dp, 640.dp, 2f); sameSpot() }

  /** The panel lays itself out in four ways, and the second step can move it from one to another. */
  @Test fun norAtAnyHeight() {
    show()
    for (font in listOf(1f, 1.3f, 2f)) for (command in listOf("rm -rf /data/tmp-build", (1..30).joinToString("\n") { "step_$it" })) for (h in 520..880 step 40) {
      height = h.dp; letters = font; req = req.copy(requestId = "r-$font-$h-${command.length}", command = command); pass(50)
      try { sameSpot() } catch (e: Throwable) { throw AssertionError("$h dp, letters x$font, ${command.length} letters: ${e.message} ${where()}", e) }
    }
  }

  @Test fun alwaysIsNotAskedBackBeforeDenyIsInSight() {
    show(360.dp, 560.dp, 2f); open()
    drag("allow-always"); tag("deny").assertIsNotDisplayed()
    // Its visible part, which a touch in its middle would miss.
    val seen = tag("allow-always").getBoundsInRoot()
    rule.onRoot().performTouchInput { click(Offset(center.x, ((seen.top + seen.bottom) / 2).toPx())) }; open()
    tag("always-sure").assertDoesNotExist(); tag("deny").assertIsDisplayed()
    tag("allow-always").performClick(); open()
    tag("always-sure").assertIsDisplayed(); assertTrue(answers.isEmpty())
  }

  private fun where() = listOf("command", "allow-once", "allow-always", "always-sure", "always-back", "deny", "below").joinToString { t ->
    runCatching { tag(t).getUnclippedBoundsInRoot().let { "$t ${it.top.value.toInt()}..${it.bottom.value.toInt()}" } }.getOrElse { "no $t" }
  }

  private fun sameSpot() {
    open()
    toTheEnd(); tag("deny").assertIsDisplayed() // the last one: "always" is right above it
    val first = tag("allow-always").getUnclippedBoundsInRoot()
    tag("allow-always").performClick(); open()
    tag("always-sure").assertIsDisplayed(); tag("deny").assertIsDisplayed()
    val sure = tag("always-sure").getUnclippedBoundsInRoot()
    assertTrue("$first was pressed first, $sure allows", sure.bottom <= first.top + 1.dp || sure.top >= first.bottom - 1.dp)
    rule.onRoot().performTouchInput { click(Offset(center.x, ((first.top + first.bottom) / 2).toPx())) }; open()
    tag("always-sure").assertDoesNotExist(); tag("allow-always").assertExists()
    assertTrue(answers.isEmpty())
  }

  @Test fun twoButtonsPressedAtOnceGiveOneAnswer() {
    show(); open()
    val presses = listOf("allow-once", "deny").map { tag(it).fetchSemanticsNode().config[SemanticsActions.OnClick].action!! }
    rule.runOnUiThread { presses.forEach { it() } }
    assertEquals(listOf("r1" to "once"), answers)
  }

  @Test fun theAgentCanStillBeStopped() {
    show(); open()
    tag("gate-stop").assertIsDisplayed().performClick(); pass(50)
    assertEquals(1, stops); assertTrue(answers.isEmpty())
  }

  @Test fun alwaysNeedsASecondPressElsewhere() {
    show(); open()
    tag("allow-always").performClick(); pass(250)
    assertTrue("one press answers nothing", answers.isEmpty())
    tag("always-sure").assertIsNotEnabled(); tag("always-sure").performClick(); pass(50)
    assertTrue("nor does a doubled one", answers.isEmpty())
    open()
    tag("always-back").performClick(); open()
    tag("always-sure").assertDoesNotExist()
    tag("allow-always").performClick(); open()
    tag("always-sure").assertIsEnabled().performClick(); pass(50)
    assertEquals(listOf("r1" to "always"), answers)
  }

  @Test fun aTapOnItsWayToSomethingElseAnswersNothing() {
    show()
    all.filter { it != "deny" }.forEach { tag("allow-$it").assertIsNotEnabled() }
    tag("deny").assertIsNotEnabled()
    pass(GateRules.GUARD_MS - 100); tag("allow-once").performClick(); pass(16)
    assertTrue(answers.isEmpty())
    pass(200); tag("allow-once").assertIsEnabled()
  }

  @Test fun theNextRequestDoesNotTakeTheTapMeantForTheLast() {
    more = 1; show(); open()
    rule.onNode(hasText("1", substring = true) and hasText("more", substring = true)).assertExists()
    tag("allow-once").performClick()
    // The answer brings the next request up in the same place, and the finger taps once more.
    req = ApprovalRequest("r2", "s", "reboot", "", all); more = 0; pass(32)
    tag("allow-once").performClick(); pass(32)
    assertEquals(listOf("r1" to "once"), answers)
    assertEquals("reboot", tag("command").words())
  }

  @Test fun oneRequestIsAnsweredOnce() {
    show(); open()
    tag("allow-once").performClick(); pass(16)
    tag("allow-session").performClick(); tag("deny").performClick(); pass(16)
    assertEquals(listOf("r1" to "once"), answers)
    // Still asked three seconds later: the answer did not get through, so it can be given again.
    pass(3200); tag("deny").assertIsEnabled().performClick(); pass(16)
    assertEquals(listOf("r1" to "once", "r1" to "deny"), answers)
  }

  @Test fun whileTheLinkIsDownNothingCanBeAnswered() {
    ready = false; show(); open()
    all.forEach { c -> tag(if (c == "deny") "deny" else "allow-$c").assertIsNotEnabled().performClick() }
    pass(50); assertTrue(answers.isEmpty())
    assertEquals("the command can still be read", "rm -rf /data/tmp-build", tag("command").words())
    ready = true; pass(50)
    tag("allow-once").assertIsEnabled().performClick(); pass(16)
    assertEquals(listOf("r1" to "once"), answers)
  }

  @Test fun weightOrder() {
    assertEquals(listOf("once", "session", "always", "weekly"), GateRules.permissions(listOf("weekly", "deny", "always", "once", "session", "once")))
    assertEquals(Reach.OTHER, GateRules.reach("weekly"))
  }
}
