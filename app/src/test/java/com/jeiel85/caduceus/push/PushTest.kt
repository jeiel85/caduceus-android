package com.jeiel85.caduceus.push

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** ntfy / UnifiedPush delivery of cron results (v0.3, docs/DECISIONS.md D-013). */
@RunWith(RobolectricTestRunner::class)
class PushTest {
  private val app get() = RuntimeEnvironment.getApplication()

  @Test fun parsesHermesCronDelivery() {
    // The exact wrapper of cron/scheduler_delivery.py (Hermes v0.23.4).
    val raw = "Cronjob Response: IT 뉴스 Threads 원고\n(job_id: 9f1c2b)\n-------------\n\n오늘의 원고입니다.\n\n둘째 문단\n\n" +
      "To stop or manage this job, send me a new message (e.g. \"stop reminder IT 뉴스 Threads 원고\")."
    val m = PushMessage.parse(raw)
    assertEquals("IT 뉴스 Threads 원고", m.title)
    assertEquals("9f1c2b", m.jobId)
    assertEquals("오늘의 원고입니다.\n\n둘째 문단", m.body)

    val plain = PushMessage.parse("  just text \r\n")
    assertNull(plain.title)
    assertNull(plain.jobId)
    assertEquals("just text", plain.body)
  }

  @Test fun notificationTextDropsMarkdown() {
    val md = "**hermes-a1** 상태를 확인했습니다.\n\n1. 게이트웨이가 `running`\n3. 실패 중: *GitHub CI 감시*\n\n```bash\nhermes -p dev cron list\n```\n\n" +
      "자세한 내용은 [Hermes 문서](https://hermes-agent.nousresearch.com/)를 참고하세요.\n## 끝"
    assertEquals(
      "hermes-a1 상태를 확인했습니다.\n\n1. 게이트웨이가 running\n3. 실패 중: GitHub CI 감시\n\nhermes -p dev cron list\n\n자세한 내용은 Hermes 문서를 참고하세요.\n끝",
      com.jeiel85.caduceus.ui.notify.ActivityNotifier.plainText(md),
    )
    assertEquals("2 * 3 = 6", com.jeiel85.caduceus.ui.notify.ActivityNotifier.plainText("2 * 3 = 6"))
  }

  @Test fun ntfyTargetFromEndpoint() {
    assertEquals(NtfyTarget("https://ntfy.sh", "upAbC123"), NtfyTarget.from("https://ntfy.sh/upAbC123?up=1"))
    assertEquals(NtfyTarget("https://push.example.com/ntfy", "upX"), NtfyTarget.from("https://push.example.com/ntfy/upX?up=1"))
    assertEquals(NtfyTarget("http://100.64.0.2:8080", "upY"), NtfyTarget.from("http://100.64.0.2:8080/upY"))
    assertNull(NtfyTarget.from("not a url"))
    assertNull(NtfyTarget.from("https://ntfy.sh/"))
  }

  @Test fun oneAlertPerRunWithinTheWindow() {
    var now = 1_000_000L
    val r = RecentAlerts(app.getSharedPreferences("r" + System.nanoTime(), Context.MODE_PRIVATE)) { now }
    assertTrue(r.claim("job"))
    assertFalse(r.claim("job"))
    assertTrue("other jobs are separate", r.claim("other"))
    now += RecentAlerts.WINDOW_MS
    assertTrue("a later run alerts again", r.claim("job"))
    assertFalse("and that later run is marked too (not dropped by the cleanup of its old mark)", r.claim("job"))
  }

  private fun broadcast(action: String, token: String?, extras: Intent.() -> Unit = {}) =
    PushReceiver().onReceive(app, Intent(action).apply { token?.let { putExtra(UnifiedPush.EXTRA_TOKEN, it) }; extras() })

  @Test fun receiverOnlyTrustsItsOwnToken() {
    val state = PushState(app)
    state.clear()
    state.startRegistration("tok-1", "io.heckel.ntfy")
    broadcast(UnifiedPush.ACTION_NEW_ENDPOINT, "someone-else") { putExtra(UnifiedPush.EXTRA_ENDPOINT, "https://evil.example/x") }
    assertNull(PushState(app).endpoint)
    broadcast(UnifiedPush.ACTION_NEW_ENDPOINT, "tok-1") { putExtra(UnifiedPush.EXTRA_ENDPOINT, "https://ntfy.sh/upAbc?up=1"); putExtra(UnifiedPush.EXTRA_ID, "e1") }
    assertEquals("https://ntfy.sh/upAbc?up=1", PushState(app).endpoint)
    val ack = shadowOf(app).broadcastIntents.last { it.action == "org.unifiedpush.android.distributor.MESSAGE_ACK" }
    assertEquals("an endpoint with an id is acknowledged (spec)", "e1", ack.getStringExtra(UnifiedPush.EXTRA_ID))
    assertEquals("io.heckel.ntfy", ack.`package`)

    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    val nm = app.getSystemService(NotificationManager::class.java)
    val body = "Cronjob Response: Morning briefing\n(job_id: e05e)\n-------------\n\nSunny.".toByteArray()
    broadcast(UnifiedPush.ACTION_MESSAGE, "intruder") { putExtra(UnifiedPush.EXTRA_BYTES_MESSAGE, body) }
    assertTrue("a broadcast with another token posts nothing", shadowOf(nm).allNotifications.isEmpty())
    broadcast(UnifiedPush.ACTION_MESSAGE, "tok-1") { putExtra(UnifiedPush.EXTRA_BYTES_MESSAGE, body); putExtra(UnifiedPush.EXTRA_ID, "m1") }
    broadcast(UnifiedPush.ACTION_MESSAGE, "tok-1") { putExtra(UnifiedPush.EXTRA_BYTES_MESSAGE, body); putExtra(UnifiedPush.EXTRA_ID, "m2") }
    assertEquals("the same run rings once", 1, shadowOf(nm).allNotifications.size)
    assertEquals("Morning briefing", shadowOf(shadowOf(nm).allNotifications[0]).contentTitle)

    broadcast(UnifiedPush.ACTION_UNREGISTERED, "tok-1")
    assertNull(PushState(app).token)
  }
}
