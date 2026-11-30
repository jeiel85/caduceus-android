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

/** The ntfy events Hermes' `hooks.outbound` sends (docs/DECISIONS.md D-018), in the v0.23.4 payload shape. */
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
    val failed = HookEvent.parse(payload("on_session_end", extra = JSONObject().put("failed", true).put("platform", "tui")))!!
    assertTrue(failed.failed)
    val stopped = HookEvent.parse(payload("on_session_end", extra = JSONObject().put("interrupted", true).put("platform", "tui")))!!
    assertTrue(stopped.interrupted)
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

  @Test fun theHookEntryIsAddedReplacedAndRemovedWithoutTouchingOthers() {
    val theirs = JSONObject().put("url", "https://example.org/h").put("events", JSONArray(listOf("on_session_end")))
    val added = OutboundHooks.edit(JSONArray().put(theirs), "https://ntfy.sh/upA")
    assertEquals(2, added.length())
    assertEquals(theirs.toString(), added.getJSONObject(0).toString())
    assertTrue(OutboundHooks.has(added, "https://ntfy.sh/upA"))

    val moved = OutboundHooks.edit(added, "https://ntfy.sh/upB")
    assertEquals("replaced, not duplicated", 2, moved.length())
    assertTrue(OutboundHooks.has(moved, "https://ntfy.sh/upB") && !OutboundHooks.has(moved, "https://ntfy.sh/upA"))

    val removed = OutboundHooks.edit(moved, null)
    assertEquals(1, removed.length())
    assertEquals(theirs.toString(), removed.getJSONObject(0).toString())
    assertEquals(0, OutboundHooks.edit(null, null).length())
    assertEquals(1, OutboundHooks.edit(null, "https://ntfy.sh/upA").length())
  }

  @Test fun theHookNeverAsksForTheConversationHistory() {
    assertFalse("post_llm_call carries the whole conversation", "post_llm_call" in OutboundHooks.EVENTS)
  }
}
