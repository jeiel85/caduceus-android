package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.model.StoredMessage
import com.jeiel85.caduceus.data.net.parseStoredMessages
import com.jeiel85.caduceus.push.PushMessage
import com.jeiel85.caduceus.push.RecentAlerts
import com.jeiel85.caduceus.ui.chat.BotThread
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.chat.ThreadBlock
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.watch.AlertLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Telegram-style bots: names, the per-bot conversation, and host alerts (D-015, D-016). */
@RunWith(RobolectricTestRunner::class)
class BotThreadTest {
  private fun session(id: String, source: String, active: Double, title: String = "", profile: String? = "dev", preview: String = "") =
    SessionSummary(id, title, preview, active - 60, 3, source, lastActiveEpochSec = active, profile = profile)

  private fun profile(name: String, title: String = "", display: String = "") =
    Profile(name, "m", "p", name == "default", true, 1, "", displayName = display, botTitle = title)

  @Test fun botNameFollowsProfileYaml() {
    assertEquals("브살렐 · 개발", profile("dev", title = "브살렐 · 개발", display = "브살렐").label)
    assertEquals("브살렐", profile("dev", display = "브살렐").label)
    assertEquals("dev", profile("dev").label)
  }

  private fun cronBlock(s: SessionSummary) = ThreadBlock("s-" + s.key, s.lastActiveEpochSec, ThreadBlock.Kind.CRON, "CI", listOf(StoredMessage(Role.ASSISTANT, "CI 실패", s.lastActiveEpochSec)))

  @Test fun continuesTheMainConversationUnlessACronReportIsRightAboveTheBox() {
    val now = 100_000.0
    val app = session("a", "tui", now - 7200)
    val cron = session("c", "cron", now - 3600)
    val tg = session("t", "telegram", now - 60)
    // The run's report is the last thing shown: a reply under it continues that run (D-029).
    assertEquals("c", BotThread.target(app, listOf(cron), listOf(cronBlock(cron)), now)?.id)
    // Something came after it (a Telegram message, a host alert): the message goes to the main conversation.
    val tgBlock = ThreadBlock("s-" + tg.key, tg.lastActiveEpochSec, ThreadBlock.Kind.TELEGRAM, "", emptyList())
    assertEquals("a", BotThread.target(app, listOf(cron, tg), listOf(cronBlock(cron), tgBlock), now)?.id)
    val alert = ThreadBlock("a-1", now - 600, ThreadBlock.Kind.ALERT, "", emptyList())
    assertEquals("a", BotThread.target(app, listOf(cron), listOf(cronBlock(cron), alert), now)?.id)
    // The main conversation is newer than the report, or the report is too old.
    assertEquals("a", BotThread.target(app.copy(lastActiveEpochSec = now - 60), listOf(cron), listOf(cronBlock(cron)), now)?.id)
    val stale = session("old", "cron", now - BotThread.CONTINUE_WINDOW_SEC - 1)
    assertEquals("a", BotThread.target(app, listOf(stale), listOf(cronBlock(stale)), now)?.id)
    // The main conversation is continued however old it is, as in Telegram; with none, a new one starts.
    val weekOld = session("w", "tui", now - 7 * 86_400.0)
    assertEquals("w", BotThread.target(weekOld, emptyList(), emptyList(), now)?.id)
    assertNull(BotThread.target(null, listOf(tg), listOf(tgBlock), now))
    // The main conversation is one written here: not Telegram's, not a cron run's.
    assertEquals("a", BotThread.main(listOf(tg, cron, app, session("k", "kanban", now)))?.id)
    assertNull(BotThread.main(listOf(tg, cron)))
  }

  @Test fun kanbanWorkerRunIsNeverContinuedButStaysInTheTimeline() {
    val now = 100_000.0
    // A Tasks card ran on this bot a minute ago; Hermes refuses to resume its transcript (error 4132).
    val worker = session("local-8fd9", "kanban", now - 60, title = "앱 R8 검사 실패 정리")
    val app = session("a", "tui", now - 3600)
    assertEquals("the user's own chat is continued past the card's run", "a", BotThread.main(listOf(worker, app))?.id)
    assertNull("only a card's run: start a new conversation", BotThread.main(listOf(worker)))
    val b = BotThread.block(worker, listOf(StoredMessage(Role.USER, "작업 지시", 1.0), StoredMessage(Role.ASSISTANT, "검사 2건 실패", 2.0)))!!
    assertEquals(ThreadBlock.Kind.TASK, b.kind)
    assertEquals("앱 R8 검사 실패 정리", b.label)
    assertEquals(2, b.messages.size)
  }

  @Test fun cronRunShowsOnlyItsAnswerAndSilentRunsVanish() {
    val s = session("c", "cron", 1000.0, title = "GitHub CI 감시 · Nov 30 09:00")
    val msgs = listOf(StoredMessage(Role.USER, "[IMPORTANT: You are running as a scheduled cron job]", 1.0), StoredMessage(Role.ASSISTANT, "CI 2건 실패", 2.0))
    val b = BotThread.block(s, msgs)!!
    assertEquals(ThreadBlock.Kind.CRON, b.kind)
    assertEquals("GitHub CI 감시", b.label)
    assertEquals(listOf("CI 2건 실패"), b.messages.map { it.text })
    assertNull(BotThread.block(s, listOf(StoredMessage(Role.ASSISTANT, "[SILENT]", 2.0))))
    assertEquals(2, BotThread.block(session("t", "telegram", 1000.0), msgs)!!.messages.size)
  }

  @Test fun alertsOlderThanLoadedSessionsWaitForThem() {
    val s = ThreadBlock("s", 5000.0, ThreadBlock.Kind.CHAT, "", emptyList())
    val old = AlertEntry("a1", AlertEntry.KIND_ALERT, "뵈뵈", "old", "", 1_000_000L, profile = "mail")
    val new = AlertEntry("a2", AlertEntry.KIND_ALERT, "뵈뵈", "new", "", 6_000_000L, profile = "mail")
    val alerts = listOf(old, new).map(BotThread::alertBlock)
    assertEquals(listOf("s", "a-a2"), BotThread.merge(listOf(s), alerts, complete = false).map { it.key })
    assertEquals(listOf("a-a1", "s", "a-a2"), BotThread.merge(listOf(s), alerts, complete = true).map { it.key })
  }

  @Test fun threadAlertsStayOnTheirServerAndArriveLive() {
    val mine = AlertEntry("a1", AlertEntry.KIND_ALERT, "뵈뵈", "mine", "", 1_000L, serverId = "s1", profile = "mail")
    val other = AlertEntry("a2", AlertEntry.KIND_ALERT, "뵈뵈", "other server", "", 2_000L, serverId = "s2", profile = "mail")
    assertEquals(listOf("a1"), BotThread.alertsOf(listOf(mine, other), "s1", "mail").map { it.id })

    val app = org.robolectric.RuntimeEnvironment.getApplication()
    val store = com.jeiel85.caduceus.data.store.ServerStore(app.getSharedPreferences("thread_vm", android.content.Context.MODE_PRIVATE), object : com.jeiel85.caduceus.data.store.SecretBox {
      override fun seal(plain: String) = plain
      override fun open(sealed: String) = sealed
    })
    val alerts = kotlinx.coroutines.flow.MutableStateFlow(listOf(mine, other))
    // Offline (no link): nothing to continue, but the bot's alerts from this server are shown...
    val vm = com.jeiel85.caduceus.ui.chat.ThreadViewModel(com.jeiel85.caduceus.data.Connection(okhttp3.OkHttpClient(), store), "s1", "mail", alerts, linkWaitMs = 0, now = { 2.5 })
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    assertTrue(vm.state.value.resolved)
    assertEquals(listOf("a-a1"), vm.state.value.blocks.map { it.key })
    // ...and one recorded while the conversation is open (opened at 2.5 s) arrives in the live chat below, not above it (D-023).
    alerts.value = alerts.value + mine.copy(id = "a3", atMs = 3_000L)
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    assertEquals(listOf("a-a1"), vm.state.value.blocks.map { it.key })
    assertEquals(listOf("a-a3"), vm.state.value.arrivals.map { it.key })
  }

  @Test fun onlySessionsNewSinceOpeningArriveAndKeepUpdating() {
    val history = session("h", "chat", 1000.0)
    val live = session("me", "chat", 1100.0)
    val seen = listOf(history, live).associate { it.id to BotThread.mark(it) }
    val cron = session("c", "cron", 1200.0)
    // A new cron run arrives; the live chat's own session and the history do not.
    val page = listOf(cron, live.copy(messageCount = 9, lastActiveEpochSec = 1300.0), history.copy(messageCount = 5, lastActiveEpochSec = 1250.0))
    assertEquals(listOf("c"), BotThread.arrivals(page, seen, emptySet(), skip = setOf("me")).map { it.id })
    // Once seen, an arrival comes back only when it has changed (a run still writing its answer).
    val seenAfter = seen + ("c" to BotThread.mark(cron))
    assertTrue(BotThread.arrivals(listOf(cron), seenAfter, setOf("c"), setOf("me")).isEmpty())
    val grown = cron.copy(messageCount = 4, lastActiveEpochSec = 1260.0)
    assertEquals(listOf("c"), BotThread.arrivals(listOf(grown), seenAfter, setOf("c"), setOf("me")).map { it.id })
  }

  @Test fun arrivalsLandAtTheEndAndUpdateInPlace() {
    val mine = listOf(ChatMessage("u1", Role.USER, "안녕"), ChatMessage("a1", Role.ASSISTANT, "네"))
    val cron = ThreadBlock("s-c", 1.0, ThreadBlock.Kind.CRON, "CI", listOf(StoredMessage(Role.ASSISTANT, "빌드 통과", 1.0)))
    val placed = BotThread.placeArrivals(mine, listOf(cron))
    assertEquals(listOf("u1", "a1", "x-s-c#0"), placed.map { it.key })
    assertTrue("a reply to a cron result is framed as one", placed.last().cronReport)
    assertEquals(cron, BotThread.arrivalLabels(listOf(cron))["x-s-c#0"])
    // The user answers, then the run's block changes: it is updated where it is, and the answer stays after it.
    val answered = placed + ChatMessage("u2", Role.USER, "고마워")
    val task = ThreadBlock("s-k", 2.0, ThreadBlock.Kind.TASK, "카드", listOf(StoredMessage(Role.USER, "할 일", 2.0)))
    val updated = cron.copy(messages = listOf(StoredMessage(Role.ASSISTANT, "빌드 통과, 배포 완료", 3.0)))
    val again = BotThread.placeArrivals(answered, listOf(updated, task))
    assertEquals(listOf("u1", "a1", "x-s-c#0", "u2", "x-s-k#0"), again.map { it.key })
    assertEquals("빌드 통과, 배포 완료", again[2].text)
    // A block whose key starts like another's is still told apart.
    val similar = ThreadBlock("s-c-2", 4.0, ThreadBlock.Kind.CHAT, "", listOf(StoredMessage(Role.ASSISTANT, "다른 것", 4.0)))
    assertEquals(6, BotThread.placeArrivals(again, listOf(updated, task, similar)).size)
  }

  @Test fun rowsPerBotNewestFirstWithUnread() {
    val profiles = listOf(profile("default", "드보라 · 종합 비서"), profile("dev", "브살렐 · 개발"), profile("mail", "뵈뵈 · 메일"))
    val sessions = listOf(
      session("c", "cron", 2000.0, title = "GitHub CI 감시 · Nov 30 09:00", preview = "[IMPORTANT: You are running…"),
      session("t", "telegram", 2500.0, profile = "default", preview = "안녕"),
    )
    val alert = AlertEntry("a", AlertEntry.KIND_ALERT, "뵈뵈 · 메일", "[개발] GitHub 알림\n본문", "", 3_000_000L, serverId = "s", profile = "mail")
    val rows = BotThread.rows(profiles, sessions, listOf(alert)) { 1500.0 }
    assertEquals(listOf("mail", "default", "dev"), rows.map { it.profile.name })
    assertEquals("[개발] GitHub 알림", rows[0].preview)
    assertEquals(1, rows[0].unread)
    assertEquals("the user's own Telegram chat is not unread", 0, rows[1].unread)
    assertEquals("a cron run is named, not its prompt", "GitHub CI 감시", rows[2].preview)
    assertTrue(rows[2].cron)
  }

  @Test fun alertLogParsesTaggedAndUntaggedEntries() {
    val log = "=== 2026-11-30 11:17:02 KST [mail]\n[개발] 메일 1건\n두 번째 줄\n\n=== 2026-11-30 11:30:00 KST\n서버 정상\n\n"
    val e = AlertLog.parse(log)
    assertEquals(2, e.size)
    assertEquals("mail", e[0].profile)
    assertEquals("[개발] 메일 1건\n두 번째 줄", e[0].text)
    assertNull("no tag = the default bot", e[1].profile)
    assertTrue(AlertLog.isLogFile("alerts-2026-11-30.log"))
  }

  @Test fun alertLogDiffNotifiesOnlyWhatIsNew() {
    val a = AlertLog.Entry("t1", "mail", "one")
    val b = AlertLog.Entry("t2", "dev", "two")
    val c = AlertLog.Entry("t3", null, "three")
    val (first, none) = AlertLog.diff(null, listOf("alerts-2026-11-30.log" to listOf(a)))
    assertTrue("old alerts are not news", none.isEmpty())
    val (mark, fresh) = AlertLog.diff(first, listOf("alerts-2026-11-30.log" to listOf(a, b)))
    assertEquals(listOf(b), fresh)
    // Midnight: the rest of yesterday's file, then today's.
    val (next, overnight) = AlertLog.diff(mark, listOf("alerts-2026-11-30.log" to listOf(a, b, c), "alerts-2026-12-01.log" to listOf(a)))
    assertEquals(listOf(c, a), overnight)
    assertEquals(AlertLog.Mark("alerts-2026-12-01.log", 1), next)
    assertEquals(next, AlertLog.Mark.decode(next!!.encode()))
    assertTrue("a replaced file repeats nothing", AlertLog.diff(AlertLog.Mark("alerts-2026-12-01.log", 5), listOf("alerts-2026-12-01.log" to listOf(a))).second.isEmpty())
  }

  @Test fun hostAlertPushCarriesItsBot() {
    val m = PushMessage.parse("""{"type":"caduceus.alert","profile":"mail","text":"[개발] 메일"}""")
    assertEquals("mail", m.profile)
    assertEquals("[개발] 메일", m.body)
    assertNull("plain ntfy text is not a host alert", PushMessage.parse("hello").profile)
    assertEquals("same text, same key, from either path", RecentAlerts.alertKey("x\n"), RecentAlerts.alertKey("x"))
  }

  @Test fun storedMessagesKeepTextRowsInOrder() {
    val body = """{"messages":[{"id":3,"role":"assistant","content":"답","timestamp":12.5},{"id":1,"role":"user","content":"질문"},{"id":2,"role":"tool","content":"x"},{"id":4,"role":"assistant","content":""}]}"""
    val m = parseStoredMessages(body)
    assertEquals(listOf("질문", "답"), m.map { it.text })
    assertEquals(12.5, m[1].atEpochSec, 0.0)
  }

  @Test fun continuedCronRunHidesItsPrompt() {
    val msgs = listOf(ChatMessage("1", Role.USER, "[IMPORTANT: cron]"), ChatMessage("2", Role.ASSISTANT, "결과"), ChatMessage("3", Role.USER, "승인"))
    assertEquals(listOf("2", "3"), ChatViewModel.withoutPrompt(msgs).map { it.key })
  }
}
