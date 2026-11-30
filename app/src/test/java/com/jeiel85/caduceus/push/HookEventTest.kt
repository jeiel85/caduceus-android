package com.jeiel85.caduceus.push

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The ntfy events the server's shell hook sends (docs/DECISIONS.md D-018), in the shape measured on hermes-a1 (Hermes v0.23.4). */
@RunWith(RobolectricTestRunner::class)
class HookEventTest {
  private fun payload(name: String, session: String = "20261130_101500_ab12", profile: String = "writer", extra: JSONObject) =
    JSONObject().put("hook_event_name", name).put("profile", profile).put("tool_name", JSONObject.NULL)
      .put("session_id", session).put("cwd", "/opt/data").put("extra", extra)
      .put("delivery_id", "d1").put("timestamp", "2026-11-30T10:15:00Z").toString()

  @Test fun aFinishedTurnIsDone() {
    val e = HookEvent.parse(payload("on_session_end", extra = JSONObject().put("completed", true).put("failed", false).put("interrupted", false).put("platform", "tui").put("turn_id", "t1")))!!
    assertEquals(HookEvent.Kind.DONE, e.kind)
    assertEquals("writer", e.profile)
    assertEquals("20261130_101500_ab12", e.sessionId)
    assertFalse(e.failed)
    assertFalse(e.interrupted)
    assertTrue("a dashboard chat is the app's", e.ours)
  }

  @Test fun failedAndStoppedTurnsAreMarked() {
    val failed = HookEvent.parse(payload("on_session_end", extra = JSONObject().put("completed", true).put("failed", true).put("platform", "tui")))!!
    assertTrue(failed.failed)
    assertTrue("a failed turn is still announced", failed.finished)
    val stopped = HookEvent.parse(payload("on_session_end", extra = JSONObject().put("completed", true).put("interrupted", true).put("platform", "tui")))!!
    assertTrue(stopped.interrupted)
    assertFalse(stopped.finished)
  }

  @Test fun theSecondEventOfALostConnectionIsNotAFinishedTurn() {
    // Measured: closing the socket fires on_session_end again with completed=false, interrupted=true.
    val e = HookEvent.parse(payload("on_session_end", extra = JSONObject().put("completed", false).put("failed", false).put("interrupted", true).put("platform", "tui")))!!
    assertFalse(e.finished)
    assertFalse("no completed flag at all is not a finished turn either", HookEvent.parse(payload("on_session_end", extra = JSONObject().put("platform", "tui")))!!.finished)
  }

  @Test fun aFinishedTurnCountsOnlyWhenItRanInTheApp() {
    for (platform in listOf("cli", "", "oneshot", "acp")) {
      assertFalse("$platform is not the app", HookEvent.parse(payload("on_session_end", extra = JSONObject().put("completed", true).put("platform", platform)))!!.ours)
    }
  }

  @Test fun anApprovalCarriesItsRedactedCommand() {
    val e = HookEvent.parse(
      payload("on_human_input_request", extra = JSONObject().put("kind", "approval").put("request_id", "r9").put("prompt", "rm -rf /tmp/cache").put("platform", "cli")),
    )!!
    assertEquals(HookEvent.Kind.APPROVAL, e.kind)
    assertEquals("rm -rf /tmp/cache", e.prompt)
    assertEquals("r9", e.requestId)
    assertTrue("a platform the app does not know is kept", e.ours)
  }

  @Test fun aQuestionIsAClarify() {
    val e = HookEvent.parse(payload("on_human_input_request", extra = JSONObject().put("kind", "clarify").put("prompt", "Which branch?")))!!
    assertEquals(HookEvent.Kind.CLARIFY, e.kind)
  }

  @Test fun promptsTheAppCannotAnswerAreDropped() {
    assertNull(HookEvent.parse(payload("on_human_input_request", extra = JSONObject().put("kind", "sudo").put("prompt", "password"))))
    assertNull(HookEvent.parse(payload("on_human_input_request", extra = JSONObject().put("kind", "elicitation"))))
  }

  @Test fun otherPlatformsSessionsAreNotOurs() {
    for (platform in listOf("telegram", "cron", "Discord")) {
      val e = HookEvent.parse(payload("on_session_end", extra = JSONObject().put("platform", platform)))!!
      assertFalse("$platform is not the app's", e.ours)
    }
    assertFalse("no session to open", HookEvent.parse(payload("on_session_end", session = "", extra = JSONObject().put("platform", "tui")))!!.ours)
  }

  @Test fun anythingElseIsNotAHookEvent() {
    assertNull(HookEvent.parse("Cronjob Response: x\n(job_id: 1)\n---\n\nhello"))
    assertNull(HookEvent.parse("""{"type":"caduceus.alert","profile":"mail","text":"hi"}"""))
    assertNull(HookEvent.parse(payload("post_llm_call", extra = JSONObject())))
    assertNull(HookEvent.parse("{not json"))
    assertNull(HookEvent.parse(JSONArray().put(1).toString()))
  }
}
