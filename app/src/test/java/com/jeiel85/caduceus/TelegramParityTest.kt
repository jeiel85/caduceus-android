package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.model.StoredMessage
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.ui.chat.BotThread
import com.jeiel85.caduceus.ui.chat.ChatViewModel
import com.jeiel85.caduceus.ui.chat.ThreadBlock
import com.jeiel85.caduceus.ui.notify.AlertEntry
import com.jeiel85.caduceus.watch.AlertLog
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId

/**
 * docs/DECISIONS.md D-029, on the shape of hermes-a1's markleaf bot on 2026-12-04: host alerts the
 * phone never heard of come from the server's log, in Telegram's order among the cron runs, and a
 * message typed at 15:05 goes to the main conversation, not to the 13:28 cron run that said nothing.
 * Alert texts are made up; times and tags are the real ones.
 */
@RunWith(RobolectricTestRunner::class)
class TelegramParityTest {
  private val seoul = ZoneId.of("Asia/Seoul")
  private fun at(hm: String) = AlertLog.epochSec("2026-12-04 $hm KST")!!

  private val log = listOf(
    "00:21:51" to "markleaf", "02:04:34" to "mvp", "04:37:17" to "mail",
    "09:05:28" to "markleaf", "09:07:59" to "markleaf", "09:09:00" to "markleaf", "09:29:32" to "markleaf",
    "09:32:21" to "markleaf", "09:32:22" to "markleaf", "11:49:40" to "dev",
    "15:02:42" to "markleaf", "15:04:43" to "markleaf", "15:06:14" to "markleaf", "15:06:45" to "markleaf",
  ).joinToString("") { (t, p) -> "=== 2026-12-04 $t KST [$p]\n이슈 봇 $t 보고\n둘째 줄\n\n" }

  private fun cron(id: String, hm: String) = SessionSummary(id, "markleaf CI 감시 · Dec 04 $hm", "", at("$hm:00") - 30, 2, "cron", lastActiveEpochSec = at("$hm:00"), profile = "markleaf")

  @Test fun alertStampsReadInTheHostsZone() {
    assertEquals(1_796_342_728.0, AlertLog.epochSec("2026-12-04 09:05:28 KST")!!, 0.0)
    assertEquals(AlertLog.epochSec("2026-12-04 00:05:28 UTC")!!, AlertLog.epochSec("2026-12-04 09:05:28 KST")!!, 0.0)
    assertNull(AlertLog.epochSec("yesterday"))
    assertEquals("alerts-2026-12-04.log", AlertLog.fileName(at("00:21:51"), seoul))
    assertEquals("alerts-2026-12-03.log", AlertLog.fileName(at("00:21:51"), ZoneId.of("UTC")))
  }

  @Test fun dayOfMarkleafShowsInTelegramsOrder() {
    val logged = BotThread.logged("alerts-2026-12-04.log", AlertLog.parse(log)).filter { it.profile == "markleaf" }
    assertEquals(11, logged.size)
    // The phone heard of two of them only (an ntfy push at 15:02, the 15-minute check at 09:45, without the markdown).
    val phone = listOf(
      AlertEntry("p1", AlertEntry.KIND_ALERT, "느헤미야", "이슈 봇 15:02:42 보고\n둘째 줄", "", (at("15:02:50") * 1000).toLong(), serverId = "s", profile = "markleaf"),
      AlertEntry("p2", AlertEntry.KIND_ALERT, "느헤미야", "이슈 봇 09:29:32 보고 둘째 줄", "", (at("09:45:00") * 1000).toLong(), serverId = "s", profile = "markleaf"),
      // Only on the phone (the log was cut short, or a day not read): kept.
      AlertEntry("p3", AlertEntry.KIND_ALERT, "느헤미야", "로그에 없는 알림", "", (at("12:00:00") * 1000).toLong(), serverId = "s", profile = "markleaf"),
    )
    val host = BotThread.hostAlerts(logged, phone)
    assertEquals("one alert per send: the phone's copies of logged ones are not repeated", 12, host.size)
    val p1 = host.single { "a-p1" in it.keys }
    assertEquals("the log's time, not when the phone heard of it", at("15:02:42"), p1.atEpochSec, 0.0)
    assertEquals(listOf("l-alerts-2026-12-04.log#10", "a-p1"), p1.keys)

    val ci = cron("c0927", "09:27")
    val ciBlock = BotThread.block(ci, listOf(StoredMessage(Role.USER, "[IMPORTANT: cron]", 1.0), StoredMessage(Role.ASSISTANT, "CI 실패: build", 2.0)))!!
    val silent = cron("c1328", "13:28")
    assertNull("the 13:28 run said nothing", BotThread.block(silent, listOf(StoredMessage(Role.USER, "[IMPORTANT: cron]", 1.0), StoredMessage(Role.ASSISTANT, "[SILENT]", 2.0))))
    val timeline = BotThread.merge(listOf(ciBlock), host.map { it.block() }, complete = true)
    val times = timeline.map { java.time.Instant.ofEpochMilli((it.atEpochSec * 1000).toLong()).atZone(seoul).toLocalTime().toString().take(5) }
    assertEquals(
      listOf("00:21", "09:05", "09:07", "09:09", "09:27", "09:29", "09:32", "09:32", "12:00", "15:02", "15:04", "15:06", "15:06"),
      times,
    )
    assertEquals(ThreadBlock.Kind.CRON, timeline[4].kind)

    // 15:05, after the 15:04 alert: "??" goes to the main conversation (none yet: a new one), not the silent 13:28 run.
    val shownAt1505 = timeline.filter { it.atEpochSec <= at("15:05:00") }
    assertNull(BotThread.target(null, listOf(silent, ci), shownAt1505, at("15:05:00")))
    val main = SessionSummary("main", "", "", at("10:11:00"), 4, "tui", lastActiveEpochSec = at("10:11:00"), profile = "markleaf")
    assertEquals("main", BotThread.target(main, listOf(silent, ci), shownAt1505, at("15:05:00"))?.id)
    // 09:28, right under the CI failure: a reply has that run's context.
    val shownAt0928 = timeline.filter { it.atEpochSec <= at("09:28:00") }
    assertEquals("c0927", BotThread.target(null, listOf(ci), shownAt0928, at("09:28:00"))?.id)
  }

  @Test fun aLinkedAlertIsOneAlertThoughThePhoneDroppedTheLink() {
    val text = "Repository watcher: [issue #42](https://github.com/acme/repo/issues/42) needs attention"
    val logged = BotThread.logged("alerts-2026-12-04.log", AlertLog.parse("=== 2026-12-04 09:05:28 KST [markleaf]\n$text\n\n"))
    // What ActivityNotifier.botAlert stores: the plain text, the link's address gone.
    val phone = AlertEntry("p", AlertEntry.KIND_ALERT, "", com.jeiel85.caduceus.ui.notify.ActivityNotifier.plainText(text), "", (at("09:06:00") * 1000).toLong(), serverId = "s", profile = "markleaf")
    val host = BotThread.hostAlerts(logged, listOf(phone))
    assertEquals(1, host.size)
    assertEquals(listOf("l-alerts-2026-12-04.log#0", "a-p"), host.single().keys)
  }

  @Test fun mainConversationIsAskedForBySource() {
    val server = MockWebServer()
    server.enqueue(MockResponse().addHeader("Content-Type", "application/json").setBody("""{"sessions":[{"id":"m","source":"tui","started_at":10,"last_active":90}],"total":1}"""))
    server.start()
    try {
      val api = HermesApi(OkHttpClient(), server.url("/"), object : TokenSource {
        override fun token() = "t"
        override fun invalidate() {}
      })
      val page = api.sessions("markleaf", 5, source = "tui")
      assertEquals("m", BotThread.main(page.items)?.id)
      val url = server.takeRequest().requestUrl!!
      assertEquals("tui", url.queryParameter("source"))
      assertEquals("markleaf", url.queryParameter("profile"))
      assertEquals("recent", url.queryParameter("order"))
    } finally {
      server.shutdown()
    }
  }

  /**
   * D-033, on hermes-a1's markleaf bot on 2026-12-07: the main conversation was last written to on
   * 12-05 (three messages the bot never answered) and the issue bot reported at 09:02 on 12-07. The
   * report goes below that conversation, right above the message box, as in Telegram; older ones stay above.
   */
  @Test fun alertNewerThanTheMainConversationSitsBelowIt() {
    val day = { d: String -> AlertLog.epochSec("2026-12-0$d KST")!! }
    val older = ThreadBlock("l-a#0", day("5 09:05:32"), ThreadBlock.Kind.ALERT, "", listOf(StoredMessage(Role.ASSISTANT, "12-05 보고", 0.0)))
    val newer = ThreadBlock("l-b#0", day("7 09:02:10"), ThreadBlock.Kind.ALERT, "", listOf(StoredMessage(Role.ASSISTANT, "[markleaf 이슈 봇] 시작 (live)", 0.0)))
    val mainSince = day("5 19:40:00")
    val (above, below) = BotThread.aroundLive(listOf(older, newer), mainSince)
    assertEquals(listOf("l-a#0"), above.map { it.key })
    assertEquals(listOf("l-b#0"), below.map { it.key })
    // In the live chat: the old conversation's messages first, then the report, as a new message lands in Telegram.
    val row = { k: String, t: String -> com.jeiel85.caduceus.data.model.ChatMessage(k, Role.USER, t) }
    val transcript = listOf(row("h-1", "PR에 드래프트 나서 머지 안 된 애들 정리해줄 수 있어"), row("h-2", "어디까지 진행됐어"))
    val shown = BotThread.placeArrivals(transcript, emptyList(), below)
    assertEquals(listOf("h-1", "h-2", "x-l-b#0#0"), shown.map { it.key })
    // The user writes, a cron result arrives, then "load older" finds a 12-06 run that is still newer than
    // the 12-05 conversation: it goes between the transcript and the 09:02 report, not under the new rows.
    val cron = ThreadBlock("s-new", day("7 09:40:00"), ThreadBlock.Kind.CRON, "CI", listOf(StoredMessage(Role.ASSISTANT, "CI 통과", 0.0)))
    val typed = BotThread.placeArrivals(shown + row("u-1", "확인했어"), listOf(cron), below)
    val paged = ThreadBlock("s-1206", day("6 08:00:00"), ThreadBlock.Kind.CRON, "CI", listOf(StoredMessage(Role.ASSISTANT, "CI 실패", 0.0)))
    assertEquals(
      listOf("h-1", "h-2", "x-s-1206#0", "x-l-b#0#0", "u-1", "x-s-new#0"),
      BotThread.placeArrivals(typed, listOf(cron), listOf(paged) + below).map { it.key },
    )
    // A new conversation (none continued) or one newer than everything: nothing moves.
    assertEquals(listOf(older, newer) to emptyList<ThreadBlock>(), BotThread.aroundLive(listOf(older, newer), null))
    assertTrue(BotThread.aroundLive(listOf(older, newer), day("7 10:00:00")).second.isEmpty())
  }

  @Test fun anOutageLeavesALineOnlyWhenItMattered() {
    assertNotNull("a reply was being written", ChatViewModel.linkGap(0, 2_000, busy = true, seen = false))
    assertTrue(ChatViewModel.linkGap(0, 2_000, busy = true, seen = false)!!.interrupted)
    assertNotNull("a restart the user watched", ChatViewModel.linkGap(0, 30_000, busy = false, seen = true))
    assertNull("a blip", ChatViewModel.linkGap(0, 3_000, busy = false, seen = true))
    assertNull("the phone dozed in the background", ChatViewModel.linkGap(0, 600_000, busy = false, seen = false))
  }
}
