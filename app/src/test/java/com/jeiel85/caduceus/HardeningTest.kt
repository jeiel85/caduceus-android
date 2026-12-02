package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.ReplyFormat
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.ui.chat.BotThread
import com.jeiel85.caduceus.ui.chat.shareable
import com.jeiel85.caduceus.ui.notify.ActivityNotifier
import com.jeiel85.caduceus.ui.notify.InputNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Small rules fixed while working through the hardening issues (#35, #45, #53). */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class HardeningTest {
  @Test fun aListPreviewDropsTheReplyPointer() {
    val sent = ReplyFormat.compose(ReplyQuote("Deploy finished: all green", fromAgent = true, cron = false), "thanks, and the logs?")
    assertEquals("thanks, and the logs?", ReplyFormat.preview(sent))
    // The server flattens a preview to one line.
    assertEquals("thanks, and the logs?", ReplyFormat.preview(sent.replace("\n\n", " ")))
    val cron = ReplyFormat.compose(ReplyQuote("report", fromAgent = true, cron = true), "run it again")
    assertEquals("run it again", ReplyFormat.preview(cron))
  }

  @Test fun aPreviewCutInsideThePointerShowsNothingRatherThanThePointer() {
    val sent = ReplyFormat.compose(ReplyQuote("a long quoted answer ".repeat(20), fromAgent = true, cron = false), "ok")
    assertEquals("", ReplyFormat.preview(sent.take(80)))
  }

  @Test fun ordinaryPreviewsAreUntouched() {
    assertEquals("[draft] hello", ReplyFormat.preview("[draft] hello"))
    assertEquals("", ReplyFormat.preview(""))
  }

  @Test fun aSharedMessageIsCutBelowTheIntentLimit() {
    assertEquals("short", shareable("short"))
    val cut = shareable("x".repeat(300_000))
    assertTrue(cut.length < 110_000 && cut.endsWith("…"))
  }

  @Test fun anNtfyApprovalAlertIsNotClearedWithTheSocketOnes() {
    // CaduceusApp clears InputNotifier.TAG at start; the ntfy alert can still be answered then.
    assertNotEquals(InputNotifier.TAG, ActivityNotifier.TAG_INPUT)
  }

  @Test fun aFailingServerIsAskedLessOftenUpToFiveMinutes() {
    assertEquals(20_000L, BotThread.pollDelay(20_000L, 0))
    assertEquals(40_000L, BotThread.pollDelay(20_000L, 1))
    assertEquals(300_000L, BotThread.pollDelay(20_000L, 4))
    assertEquals(300_000L, BotThread.pollDelay(20_000L, 50))
  }

  @Test fun picturesOfDeletedBotsAreDropped() {
    val dir = java.nio.file.Files.createTempDirectory("avatars").toFile()
    val avatars = com.jeiel85.caduceus.data.store.BotAvatars(dir)
    // Written as the cache names them: hex of the names. keepOnly must leave "ezra" and drop "gone".
    val hex = { s: String -> s.toByteArray().joinToString("") { "%02x".format(it) } }
    val folder = java.io.File(dir, hex("srv")).apply { mkdirs() }
    java.io.File(folder, hex("ezra") + ".png").writeBytes(byteArrayOf(1))
    java.io.File(folder, hex("gone") + ".png").writeBytes(byteArrayOf(1))
    avatars.keepOnly("srv", setOf("ezra"))
    assertEquals(listOf(hex("ezra") + ".png"), folder.list()!!.toList())
    dir.deleteRecursively()
  }

  @Test fun aRemovedServersAlertsLeaveTheNotificationCenter() {
    val prefs = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("t", 0)
    val history = com.jeiel85.caduceus.ui.notify.AlertHistory(prefs)
    fun entry(id: String, server: String?) = com.jeiel85.caduceus.ui.notify.AlertEntry(id, com.jeiel85.caduceus.ui.notify.AlertEntry.KIND_PUSH, "t", "b", "", System.currentTimeMillis(), serverId = server)
    history.record(entry("a", "s1")); history.record(entry("b", "s2")); history.record(entry("c", null))
    history.forgetServer("s1")
    assertEquals(setOf("b", "c"), history.entries.value.map { it.id }.toSet())
  }
}
