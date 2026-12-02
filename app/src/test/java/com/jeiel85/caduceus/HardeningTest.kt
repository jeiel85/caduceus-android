package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.store.BotAvatars
import com.jeiel85.caduceus.ui.chat.BotThread
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.chat.FilePrep
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Small rules fixed while working through the hardening issues (#53, #59, #62, #65). */
@RunWith(RobolectricTestRunner::class)
class HardeningTest {
  @Test fun aFailingServerIsAskedLessOftenUpToFiveMinutes() {
    assertEquals(20_000L, BotThread.pollDelay(20_000L, 0))
    assertEquals(40_000L, BotThread.pollDelay(20_000L, 1))
    assertEquals(300_000L, BotThread.pollDelay(20_000L, 4))
    assertEquals(300_000L, BotThread.pollDelay(20_000L, 50))
  }

  @Test fun picturesOfDeletedBotsAreDropped() {
    val dir = java.nio.file.Files.createTempDirectory("avatars").toFile()
    // Written as the cache names them: the names' UTF-8 bytes in hex.
    val hex = { s: String -> s.toByteArray().joinToString("") { "%02x".format(it) } }
    val folder = java.io.File(dir, hex("srv")).apply { mkdirs() }
    java.io.File(folder, hex("ezra") + ".png").writeBytes(byteArrayOf(1))
    java.io.File(folder, hex("gone") + ".png").writeBytes(byteArrayOf(1))
    BotAvatars(dir).keepOnly("srv", setOf("ezra"))
    assertEquals(listOf(hex("ezra") + ".png"), folder.list()!!.toList())
    dir.deleteRecursively()
  }

  @Test fun filesSentWithAMessageComeBackAsNames() {
    val sent = FilePrep.withRefs("look at these", listOf("@file:uploads/report.pdf", "@file:\"uploads/my notes.txt\""))
    assertEquals("look at these" to listOf("report.pdf", "my notes.txt"), FilePrep.splitRefs(sent))
    // A message that was only files.
    assertEquals("" to listOf("a.csv"), FilePrep.splitRefs("@file:uploads/a.csv"))
  }

  @Test fun wordsThatOnlyMentionAFileReferenceAreLeftAlone() {
    val inline = "what does @file:uploads/a.csv mean?"
    assertEquals(inline to emptyList<String>(), FilePrep.splitRefs(inline))
    // Not a closing block of its own: the reference line follows the words directly.
    val glued = "see\n@file:uploads/a.csv"
    assertEquals(glued to emptyList<String>(), FilePrep.splitRefs(glued))
    assertEquals("@file:" to emptyList<String>(), FilePrep.splitRefs("@file:"))
  }

  @Test fun aReopenedConversationShowsSentFilesAsChips() {
    val row = JSONObject().put("role", "user").put("row_id", "7").put("text", FilePrep.withRefs("check this", listOf("@file:uploads/report.pdf")))
    val m = ChatViewModel.historyMessage(row)!!
    assertEquals("check this", m.text)
    assertEquals(listOf("report.pdf"), m.files)
    // The bot's own text is never split.
    val bot = ChatViewModel.historyMessage(JSONObject().put("role", "assistant").put("text", "saved\n\n@file:uploads/out.txt"))!!
    assertEquals(emptyList<String>(), bot.files)
  }

  @Test fun aRefusedProfilePictureSaysWhy() {
    assertEquals(R.string.avatar_too_big, com.jeiel85.caduceus.ui.avatarRefusal(4069))
    assertEquals(R.string.avatar_bad_format, com.jeiel85.caduceus.ui.avatarRefusal(4070))
    assertEquals(null, com.jeiel85.caduceus.ui.avatarRefusal(4001))
    assertEquals(null, com.jeiel85.caduceus.ui.avatarRefusal(null))
  }

  @Test fun aKanbanWorkersRunIsNotUnreadInChats() {
    val bot = Profile("ezra", "", "", false, false, 0, "")
    fun session(id: String, source: String) = SessionSummary(
      id = id, title = id, preview = "", startedAtEpochSec = 100.0, messageCount = 1, source = source, profile = "ezra", lastActiveEpochSec = 100.0,
    )
    val rows = BotThread.rows(listOf(bot), listOf(session("a", "kanban"), session("b", "cron")), emptyList()) { 0.0 }
    assertEquals(1, rows.single().unread)
  }
}
