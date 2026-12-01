package com.jeiel85.caduceus.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.store.BotAvatars
import com.jeiel85.caduceus.data.store.BotNames
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.AlertHistory
import com.jeiel85.caduceus.ui.notify.InputNotifier
import com.jeiel85.caduceus.ui.notify.OpenChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Alerts shown as messages from the bot, as Telegram shows them (D-021). */
@RunWith(RobolectricTestRunner::class)
class BotNotificationTest {
  private val app get() = RuntimeEnvironment.getApplication()
  private lateinit var names: BotNames
  private lateinit var avatars: BotAvatars
  private lateinit var notifier: ActivityNotifier
  private val server = ServerConfig(id = "s", name = "hermes-a1", baseUrl = "http://x/", username = "")
  private val job = CronJob("j1", "GitHub CI 감시", "every 30m", enabled = true, paused = false, profile = "dev",
    lastStatus = "ok", lastRunAt = "2026-11-29T23:32:00+09:00", nextRunAt = null, lastError = null, prompt = "")

  @Before fun setUp() {
    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    names = BotNames(app.getSharedPreferences("bot_names_d020", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
    names.put("s", listOf(Profile("dev", "m", "p", false, true, 0, "", displayName = "브살렐", botTitle = "브살렐 · 개발")))
    avatars = BotAvatars(java.io.File(app.filesDir, "bot_avatars_test").also { it.deleteRecursively() })
    val history = AlertHistory(app.getSharedPreferences("alert_history_d020", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
    notifier = ActivityNotifier(app, history, names, avatars)
  }

  private fun posted(): List<Notification> = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

  private fun message(n: Notification) = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!.messages.single()

  @Test fun cronResultComesFromItsBot() {
    avatars.put("s", "dev", Bitmap.createBitmap(512, 400, Bitmap.Config.ARGB_8888))
    assertEquals("kept small for notifications", 192, avatars.get("s", "dev")!!.width)

    notifier.cronFinished(server, job, "cron_j1", "🔴 CI 실패\n- kunsarang · Tier 1 Verify")
    val n = posted().single()
    val m = message(n)
    assertEquals("the bot is the sender, as in Telegram", "브살렐 · 개발", m.person!!.name.toString())
    assertTrue(m.person!!.isBot)
    assertNotNull("the bot's face", m.person!!.icon)
    assertEquals("the job's name, then the result; no \"Run finished\" over a result", "GitHub CI 감시\n🔴 CI 실패\n- kunsarang · Tier 1 Verify", m.text.toString())
    assertEquals("the run's own time", java.time.OffsetDateTime.parse("2026-11-29T23:32:00+09:00").toInstant().toEpochMilli(), m.timestamp)
    assertEquals("hermes-a1", n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString())

    assertEquals("a conversation shortcut per bot (Android 11+ conversations)", "bot/s/dev", n.shortcutId)
    val shortcut = ShortcutManagerCompat.getDynamicShortcuts(app).single()
    assertEquals("브살렐 · 개발", shortcut.shortLabel.toString())
    assertEquals("the shortcut opens the bot's conversation", OpenChat("s", null, "dev", "브살렐 · 개발"), OpenChat.from(shortcut.intent))

    notifier.cronFinished(server, job.copy(id = "j2", lastStatus = "error", lastError = "boom"), null, "partial")
    val failed = posted().map(::message).first { it.text.toString() != m.text.toString() }
    assertEquals("a failed run keeps its status", "GitHub CI 감시\n" + app.getString(com.jeiel85.caduceus.R.string.watch_cron_failed) + " · boom\npartial", failed.text.toString())

    notifier.forgetServer("s")
    assertNull(avatars.get("s", "dev"))
    assertTrue(ShortcutManagerCompat.getDynamicShortcuts(app).isEmpty())
  }

  @Test fun aBotWithoutPictureGetsItsInitialAndTheDefaultBotIsHermes() {
    notifier.botAlert("s", "hermes-a1", "default", "서버 알림")
    val m = message(posted().single())
    assertEquals("Hermes", m.person!!.name.toString())
    assertNotNull(m.person!!.icon)
    assertFalse(java.io.File(app.filesDir, "bot_avatars_test").walk().any { it.isFile })
  }

  @Test fun repliesAndRequestsComeFromTheBot() {
    notifier.replied(OpenChat("s", "sess", "dev", "새 대화"), "새 대화", "**완료**했습니다", failed = false)
    val reply = message(posted().single())
    assertEquals("the bot, not the chat's title", "브살렐 · 개발", reply.person!!.name.toString())
    assertEquals("완료했습니다", reply.text.toString())

    notifier.inputNeeded(OpenChat("s", "sess", "dev", "브살렐 · 개발"), "브살렐 · 개발", clarify = false, prompt = "rm -rf build", requestId = "r1")
    val input = posted().first { it.channelId == InputNotifier.CHANNEL }
    assertEquals("approvals ring on the heads-up channel", app.getString(com.jeiel85.caduceus.R.string.notif_hook_approval) + "\nrm -rf build", message(input).text.toString())
  }
}
