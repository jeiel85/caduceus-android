package com.jeiel85.caduceus.push

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.store.BotNames
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.ui.notify.AlertHistory
import com.jeiel85.caduceus.ui.notify.OpenChat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** What the phone shows for Hermes events that came through ntfy (docs/DECISIONS.md D-018). */
@RunWith(RobolectricTestRunner::class)
class HookAlertsTest {
  private val app get() = RuntimeEnvironment.getApplication()
  private val server = ServerConfig(id = "s1", name = "hermes-a1", baseUrl = "http://x/", username = "")
  private lateinit var history: AlertHistory
  private lateinit var notifier: ActivityNotifier
  private val foreground = MutableStateFlow(false)
  private var wanted = true
  private var now = 1_000_000L
  private val filled = mutableListOf<HookEvent>()
  private lateinit var alerts: HookAlerts

  private fun posted() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
  private fun text(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
  private fun onlyAlertOnce(n: Notification) = n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
  private fun title(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()

  @Before fun setUp() {
    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    val prefs = app.getSharedPreferences("hook_alerts_test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    history = AlertHistory(prefs)
    val names = BotNames(app.getSharedPreferences("hook_alerts_names", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
    names.put("s1", listOf(Profile("writer", "m", "p", false, true, 0, "", displayName = "에스라", botTitle = "에스라 · 글쓰기")))
    notifier = ActivityNotifier(app, history, names)
    alerts = HookAlerts({ wanted }, foreground, { server }, names, notifier, { _, e, _ -> filled += e }) { now }
  }

  private fun done(session: String = "sess1", platform: String = "tui", interrupted: Boolean = false, failed: Boolean = false, completed: Boolean = true) =
    HookEvent(HookEvent.Kind.DONE, "writer", session, platform, completed = completed, interrupted = interrupted, failed = failed)

  private fun approval(id: String = "r1", prompt: String = "rm -rf build") =
    HookEvent(HookEvent.Kind.APPROVAL, "writer", "sess1", "tui", prompt = prompt, requestId = id)

  @Test fun aFinishedAnswerIsAnnouncedThenFilledIn() {
    alerts.handle(done())
    val n = posted().single()
    assertEquals("the bot's name as the title, as Telegram shows the sender (D-021)", "에스라 · 글쓰기", title(n))
    assertEquals(app.getString(R.string.notif_hook_replied), text(n))
    assertEquals("the answer is read in the background", listOf("sess1"), filled.map { it.sessionId })

    assertFalse("a new answer rings", onlyAlertOnce(n))

    // The answer arrives: it replaces the first notification (same id) without ringing again and is listed once.
    val open = OpenChat("s1", "sess1", "writer", "에스라 · 글쓰기")
    notifier.replied(open, "에스라 · 글쓰기", "**완료**: 원고를 썼습니다.", failed = false, quiet = true)
    assertEquals(1, posted().size)
    assertEquals("완료: 원고를 썼습니다.", text(posted().single()))
    assertTrue(onlyAlertOnce(posted().single()))
    assertEquals(1, history.entries.value.size)
    assertEquals(open, history.entries.value.single().openChat())
  }

  @Test fun anAnswerFilledInWhileTheAppIsOpenIsOnlyListed() {
    val open = OpenChat("s1", "sess1", "writer", "에스라")
    notifier.replied(open, "에스라", "답변입니다", failed = false, show = false, quiet = true)
    assertTrue("the user is reading it already", posted().isEmpty())
    assertEquals(1, history.entries.value.size)
  }

  @Test fun theSameAnswerFromTheSocketAndNtfyIsListedOnce() {
    val open = OpenChat("s1", "sess1", "writer", "에스라")
    notifier.replied(open, "에스라", "답변입니다", failed = false)
    notifier.replied(open, "에스라", "답변입니다", failed = false)
    assertEquals(1, history.entries.value.count { it.kind == AlertEntry.KIND_REPLY })
    assertEquals(1, posted().size)
    assertTrue("the second copy does not ring", onlyAlertOnce(posted().single()))
    notifier.replied(open, "에스라", "다른 답변", failed = false)
    assertEquals("a different answer is a new entry", 2, history.entries.value.size)
  }

  @Test fun oneAlertPerChatWithinAFewSeconds() {
    alerts.handle(done())
    alerts.handle(done())
    now += 5_000
    alerts.handle(done())
    assertEquals(1, filled.size)
    now += 20_000
    alerts.handle(done())
    assertEquals("the next turn, later, is a new alert", 2, filled.size)
    alerts.handle(done(session = "sess2"))
    assertEquals("another chat is its own", 3, filled.size)
  }

  @Test fun failedTurnsSaySo() {
    alerts.handle(done(failed = true))
    assertEquals(app.getString(R.string.notif_reply_failed) + "\n" + app.getString(R.string.notif_hook_open), text(posted().single()))
  }

  @Test fun nothingForWhatTheAppDoesNotOwnOrWhatIsOnScreen() {
    alerts.handle(done(interrupted = true))
    alerts.handle(done(completed = false, interrupted = true))
    alerts.handle(done(platform = "telegram"))
    alerts.handle(done(platform = "cli"))
    alerts.handle(done(platform = "cron"))
    foreground.value = true
    alerts.handle(done())
    alerts.handle(approval())
    foreground.value = false
    wanted = false
    alerts.handle(done())
    alerts.handle(approval())
    assertTrue(posted().isEmpty())
    assertTrue(filled.isEmpty())
  }

  @Test fun anApprovalShowsItsCommandAndOpensTheBotsChat() {
    alerts.handle(approval())
    val n = posted().single()
    assertEquals("에스라 · 글쓰기", title(n))
    assertEquals(app.getString(R.string.notif_hook_approval) + "\nrm -rf build", text(n))
    assertTrue("an approval is not a finished answer: nothing is read in the background", filled.isEmpty())
    alerts.handle(approval())
    assertEquals("a repeated delivery is shown once", 1, posted().size)
    alerts.handle(approval(id = "r2", prompt = "git push"))
    assertEquals(2, posted().size)
    assertTrue("approvals are not kept in the notification center", history.entries.value.isEmpty())
  }

  @Test fun aQuestionIsTitledAsOne() {
    alerts.handle(HookEvent(HookEvent.Kind.CLARIFY, "writer", "sess1", "tui", prompt = "Which branch?", requestId = "q1"))
    val n = posted().single()
    assertEquals(app.getString(R.string.notif_hook_clarify) + "\nWhich branch?", text(n))
  }

  @Test fun aLongCronResultReplacesNtfysCutCopy() {
    val msg = PushMessage("IT 뉴스", "처음 4096자…", "job9")
    val entry = notifier.pushed(msg)
    assertEquals(1, posted().size)
    assertEquals(1, history.entries.value.size)
    val full = "처음 4096자… 그리고 그 뒤의 나머지 전부"
    notifier.pushedFull(msg, entry, OpenChat("s1", "cron_j9", "writer", "IT 뉴스"), "hermes-a1 · 에스라", full)
    assertEquals("same notification, replaced", 1, posted().size)
    assertEquals("under the job's name, from its bot", "IT 뉴스\n" + full, text(posted().single()))
    assertEquals("에스라 · 글쓰기", title(posted().single()))
    assertTrue("filling it in does not ring again", onlyAlertOnce(posted().single()))
    assertEquals("same list entry, replaced", 1, history.entries.value.size)
    assertEquals(full, history.entries.value.single().body)
    assertEquals("the entry now opens the conversation", OpenChat("s1", "cron_j9", "writer", "IT 뉴스"), history.entries.value.single().openChat())
  }

  @Test fun theNextRunOfTheSameJobRingsAndKeepsTheEarlierEntry() {
    val first = PushMessage("IT 뉴스", "월요일 원고", "job9")
    val e1 = notifier.pushed(first)
    notifier.pushedFull(first, e1, OpenChat("s1", "cron_a", "writer", "IT 뉴스"), "", "월요일 원고 전체")
    val second = PushMessage("IT 뉴스", "화요일 원고", "job9")
    val e2 = notifier.pushed(second)
    assertNotEquals(e1, e2)
    assertFalse("a new run is a new alert", onlyAlertOnce(posted().single()))
    notifier.pushedFull(second, e2, OpenChat("s1", "cron_b", "writer", "IT 뉴스"), "", "화요일 원고 전체")
    assertEquals("one entry per run", listOf("월요일 원고 전체", "화요일 원고 전체"), history.entries.value.map { it.body }.sorted())
  }
}
