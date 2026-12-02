package com.jeiel85.caduceus.notify

import android.app.NotificationManager
import android.content.Context
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.push.PushMessage
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.ui.notify.AlertHistory
import com.jeiel85.caduceus.ui.notify.AlertHistoryLog
import com.jeiel85.caduceus.ui.notify.OpenChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The notification center's list (v0.4). */
@RunWith(RobolectricTestRunner::class)
class AlertHistoryTest {
  private val app get() = RuntimeEnvironment.getApplication()
  private val names get() = com.jeiel85.caduceus.data.store.BotNames(app.getSharedPreferences("bot_names_test", Context.MODE_PRIVATE))
  private val day = 24L * 3600 * 1000

  private fun entry(id: String, at: Long, body: String = "b") = AlertEntry(id, AlertEntry.KIND_CRON, "t-$id", body, "srv", at)

  @Test fun newestFirstAgedOutDroppedAndCapped() {
    val now = 100 * day
    var list = listOf(entry("old", now - 31 * day), entry("a", now - day))
    list = AlertHistoryLog.add(list, entry("b", now), now)
    assertEquals(listOf("b", "a"), list.map { it.id })
    assertEquals("a long text is cut", AlertHistoryLog.MAX_BODY, AlertHistoryLog.add(emptyList(), entry("x", now, "y".repeat(9_000)), now)[0].body.length)
    val many = (1..250).fold(emptyList<AlertEntry>()) { acc, i -> AlertHistoryLog.add(acc, entry("e$i", now - i), now) }
    assertEquals(AlertHistoryLog.MAX_ENTRIES, many.size)
    assertEquals("the newest are kept", "e1", many.first().id)
    assertEquals(1, AlertHistoryLog.unreadCount(list, now - day))
  }

  @Test fun storedListSurvivesAndBadRowsAreSkipped() {
    val e = AlertEntry("r1", AlertEntry.KIND_REPLY, "Hermes replied", "Done.", "Chat", 5_000, failed = true, serverId = "s", sessionId = "sess", profile = "writer", chatTitle = "Chat")
    val back = AlertHistoryLog.parse(AlertHistoryLog.serialize(listOf(e)))
    assertEquals(listOf(e), back)
    assertEquals(OpenChat("s", "sess", "writer", "Chat"), back[0].openChat())
    assertNull("no session → nothing to open", entry("c", 1).openChat())
    assertEquals(1, AlertHistoryLog.parse("""[{"id":"ok","title":"T","at":1},{"title":"no id","at":1},7,{"id":"x","title":"no time"}]""").size)
    assertTrue(AlertHistoryLog.parse("not json").isEmpty())

    var now = 10 * day
    val prefs = app.getSharedPreferences("alert_history_test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    val h = AlertHistory(prefs) { now }
    h.record(entry("a", now - 2)); h.record(entry("b", now - 1))
    h.remove("a")
    assertEquals(listOf("b"), AlertHistory(prefs) { now }.entries.value.map { it.id })
    assertEquals(1, AlertHistoryLog.unreadCount(h.entries.value, h.lastSeenMs.value))
    h.markAllRead()
    assertEquals(0, AlertHistoryLog.unreadCount(h.entries.value, AlertHistory(prefs) { now }.lastSeenMs.value))
    h.clear()
    assertTrue(AlertHistory(prefs) { now }.entries.value.isEmpty())
  }

  @Test fun expiredAlertsLeaveTheDiskWithoutANewAlert() {
    val prefs = app.getSharedPreferences("alert_history_test3", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    var now = 40 * day
    val h = AlertHistory(prefs) { now }
    h.record(entry("old", now)); h.record(entry("new", now + 20 * day))
    now += 31 * day
    AlertHistory(prefs) { now } // the app opened again after 30 days, nothing new arrived
    assertTrue("expired text is gone from storage", !prefs.getString("entries", "")!!.contains("\"old\""))
    assertTrue(prefs.getString("entries", "")!!.contains("\"new\""))
    now += 20 * day // "new" is now 31 days old
    h.markAllRead() // a long-lived process opening the center
    assertTrue(h.entries.value.isEmpty())
    assertTrue(!prefs.getString("entries", "")!!.contains("\"new\""))
  }

  @Test fun cronAlertCarriesTheRunsResult() {
    val prefs = app.getSharedPreferences("alert_history_test4", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    val h = AlertHistory(prefs)
    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    val server = ServerConfig(id = "s", name = "hermes-a1", baseUrl = "http://x/", username = "")
    val job = CronJob("j1", "GitHub CI 감시", "every 30m", enabled = true, paused = false, profile = "dev",
      lastStatus = "ok", lastRunAt = "2026-11-29T23:32:00+09:00", nextRunAt = null, lastError = null, prompt = "")
    ActivityNotifier(app, h, names).cronFinished(server, job, "cron_j1", "## CI\n\n- markleaf: **passing**")
    val body = h.entries.value.single().body
    assertTrue(body, body.startsWith(app.getString(com.jeiel85.caduceus.watch.CronWatch.statusText("ok"))))
    assertTrue("result under the status, as plain text: $body", body.endsWith("CI\n\n- markleaf: passing"))
    val n = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
    assertEquals("the job's name, then the result without \"Run finished\" (D-021)", "GitHub CI 감시\nCI\n\n- markleaf: passing", n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString())

    ActivityNotifier(app, h, names).cronFinished(server, job.copy(id = "j3"), "cron_j3", "## GitHub CI 감시\n\n- all green")
    val third = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
      .first { it.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString() != n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString() }
    assertEquals("a heading repeating the title is skipped", "GitHub CI 감시\n- all green", third.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString())
    assertEquals("the center keeps status, then the result", app.getString(com.jeiel85.caduceus.watch.CronWatch.statusText("ok")) + "\n- all green", h.entries.value.first().body)

    ActivityNotifier(app, h, names).cronFinished(server, job.copy(id = "j2"), null, null)
    assertEquals("no result: the status alone", app.getString(com.jeiel85.caduceus.watch.CronWatch.statusText("ok")), h.entries.value.first().body)
  }

  @Test fun hostAlertComesUnderItsBotsNameAndOpensItsConversation() {
    val prefs = app.getSharedPreferences("alert_history_bot", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    val h = AlertHistory(prefs)
    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    names.put("s", listOf(com.jeiel85.caduceus.data.model.Profile("mail", "m", "p", false, true, 0, "", displayName = "뵈뵈", botTitle = "뵈뵈 · 메일")))
    ActivityNotifier(app, h, names).botAlert("s", "hermes-a1", "mail", "[개발] **GitHub** 알림")
    val e = h.entries.value.single()
    assertEquals("뵈뵈 · 메일", e.title)
    assertEquals("[개발] GitHub 알림", e.body)
    assertEquals(OpenChat("s", null, "mail", "뵈뵈 · 메일"), e.openChat())
    assertEquals("an unknown bot shows its profile id", "dev", names.label("s", "dev"))
  }

  @Test fun alertsFollowTheInAppLanguageNotTheSystems() {
    val prefs = app.getSharedPreferences("alert_history_lang", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    val h = AlertHistory(prefs)
    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    val system = java.util.Locale.getDefault()
    assertEquals("the test runs with an English system", "Run finished", app.getString(com.jeiel85.caduceus.R.string.watch_cron_done))
    try {
      com.jeiel85.caduceus.AppLocale.set(app, "ko")
      val job = CronJob("jl", "아침 브리핑", "", enabled = true, paused = false, profile = "default",
        lastStatus = "ok", lastRunAt = "t", nextRunAt = null, lastError = null, prompt = "")
      ActivityNotifier(app, h, names).cronFinished(ServerConfig(id = "s", name = "a1", baseUrl = "http://x/", username = ""), job, null, null)
      assertEquals("실행을 마쳤습니다", h.entries.value.first().body)
      ActivityNotifier(app, h, names).replied(null, "chat", "done", failed = false)
      assertEquals("Hermes가 답했습니다", h.entries.value.first().title)

      com.jeiel85.caduceus.AppLocale.set(app, "")
      ActivityNotifier(app, h, names).replied(null, "chat", "done again", failed = false)
      assertEquals("following the system again, without a restart", "Hermes replied", h.entries.value.first().title)
    } finally {
      com.jeiel85.caduceus.AppLocale.set(app, "")
      java.util.Locale.setDefault(system)
    }
  }

  @Test fun alertsAreKeptEvenWhenAndroidShowsNothing() {
    val prefs = app.getSharedPreferences("alert_history_test2", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    val h = AlertHistory(prefs)
    val notifier = ActivityNotifier(app, h, names)
    val nm = app.getSystemService(NotificationManager::class.java)
    shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    notifier.pushed(PushMessage("Morning briefing", "**Sunny**", "e05e"))
    assertTrue(shadowOf(nm).allNotifications.isEmpty())
    assertEquals("Morning briefing", h.entries.value.single().title)
    assertEquals("Sunny", h.entries.value.single().body)

    shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    notifier.pushed(PushMessage("Evening", "Rain.", "e06"))
    val tap = shadowOf(shadowOf(nm).allNotifications.single().contentIntent).savedIntent
    assertTrue("an ntfy alert has no chat: tapping it opens the center", tap.getBooleanExtra(OpenChat.EXTRA_OPEN_CENTER, false))
    assertEquals(2, h.entries.value.size)
  }

  @Test fun aRemovedServerTakesItsAlertsAlong() {
    val history = AlertHistory(app.getSharedPreferences("ah_forget" + System.nanoTime(), Context.MODE_PRIVATE))
    val now = System.currentTimeMillis()
    history.record(entry("a", now).copy(serverId = "gone"))
    history.record(entry("b", now).copy(serverId = "kept"))
    history.record(entry("c", now))
    history.forgetServer("gone")
    assertEquals(setOf("b", "c"), history.entries.value.map { it.id }.toSet())
  }
}
