package com.jeiel85.caduceus

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.jeiel85.caduceus.data.CheckStep
import com.jeiel85.caduceus.data.ConnectionCheck
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.StoredMessage
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.data.net.parseModelOptions
import com.jeiel85.caduceus.data.net.parseSessions
import com.jeiel85.caduceus.ui.chat.ChatExport
import com.jeiel85.caduceus.ui.chat.FilePrep
import com.jeiel85.caduceus.ui.chat.ImagePrep
import com.jeiel85.caduceus.ui.chat.ModelPick
import com.jeiel85.caduceus.ui.chat.SharedContent
import com.jeiel85.caduceus.ui.chat.ThreadBlock
import com.jeiel85.caduceus.ui.lock.AppLock
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What came out of the comparison with other clients (docs/DESIGN.md §2.4): pin and archive, the model sheet, shared content, the app lock, the connection check. */
@RunWith(RobolectricTestRunner::class)
class ProposalsTest {
  private val seen = mutableListOf<RecordedRequest>()

  private fun withServer(answer: (RecordedRequest) -> MockResponse, run: (HermesApi) -> Unit) {
    val server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse { seen += request; return answer(request) }
    }
    server.start()
    try {
      run(HermesApi(OkHttpClient(), server.url("/"), object : TokenSource {
        override fun token(): String? = null
        override fun invalidate() = Unit
      }))
    } finally { server.shutdown() }
  }

  private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).addHeader("Content-Type", "application/json").setBody(body)

  // ── pin and archive ────────────────────────────────────────────────────────────

  @Test fun theArchiveIsAskedForAsAListOfItsOwn() = withServer({ json("""{"sessions":[{"id":"a1","started_at":1,"archived":true,"profile":"dev"}],"total":1}""") }) { api ->
    val one = api.sessions("dev", archived = true)
    assertEquals("only", seen.last().requestUrl!!.queryParameter("archived"))
    assertTrue(one.items.single().archived)
    api.sessions(null, archived = true)
    assertEquals("/api/profiles/sessions", seen.last().requestUrl!!.encodedPath)
    assertEquals("only", seen.last().requestUrl!!.queryParameter("archived"))
    // The ordinary list does not name the archive at all: an older server would refuse a word it does not know.
    api.sessions("dev")
    assertNull(seen.last().requestUrl!!.queryParameter("archived"))
  }

  @Test fun aFlagIsSetInTheOwningProfileAndTheOtherLeftAlone() = withServer({ json("""{"ok":true}""") }) { api ->
    api.setSessionFlags("s 1", "research", pinned = true)
    val pin = seen.last()
    assertEquals("PATCH", pin.method)
    assertEquals("/api/sessions/s%201", pin.requestUrl!!.encodedPath)
    val body = JSONObject(pin.body.readUtf8())
    assertTrue(body.getBoolean("pinned"))
    assertEquals("research", body.getString("profile"))
    assertFalse(body.has("archived"))
    api.setSessionFlags("s1", null, archived = false)
    val back = JSONObject(seen.last().body.readUtf8())
    assertFalse(back.getBoolean("archived"))
    assertFalse(back.has("pinned"))
    assertFalse(back.has("profile"))
  }

  @Test fun aRowWithoutTheFlagIsNotArchived() {
    assertFalse(parseSessions("""{"sessions":[{"id":"x","started_at":1}]}""", searched = false).items.single().archived)
  }

  // ── model and thinking effort ──────────────────────────────────────────────────

  @Test fun modelOptionsListProvidersThatHaveModels() {
    val o = parseModelOptions(
      """{"model":"claude-sonnet-5-5","provider":"anthropic","providers":[
         {"slug":"anthropic","name":"Anthropic","models":["claude-sonnet-5-5","claude-haiku-5-5"],"is_current":true},
         {"slug":"openrouter","models":["x/y"]},
         {"slug":"empty","name":"Signed out","models":[]},
         {"name":"no slug","models":["z"]}]}""",
    )
    assertEquals(listOf("anthropic", "openrouter"), o.providers.map { it.slug })
    assertEquals("openrouter", o.providers[1].name)
    assertEquals(listOf("claude-sonnet-5-5", "claude-haiku-5-5"), o.providers[0].models)
    assertEquals("anthropic", o.provider)
  }

  @Test fun aServerWithoutTheModelListSaysSo() {
    withServer({ json("""{"detail":"Not Found"}""", 404) }) { api -> assertNull(api.modelOptions("dev")) }
    withServer({ json("""{"providers":[],"model":"m","provider":"p"}""") }) { api ->
      assertEquals("m", api.modelOptions("dev")!!.model)
      assertEquals("dev", seen.last().requestUrl!!.queryParameter("profile"))
    }
  }

  @Test fun aPickedModelNamesItsProvider() {
    assertEquals("claude-haiku-5-5 --provider anthropic", ModelPick.value("claude-haiku-5-5", "anthropic"))
    assertEquals("claude-haiku-5-5", ModelPick.value("claude-haiku-5-5", ""))
  }

  @Test fun anEffortTheListDoesNotNameIsStillShown() {
    assertEquals(ModelPick.EFFORTS, ModelPick.efforts(null))
    assertEquals(ModelPick.EFFORTS, ModelPick.efforts("high"))
    assertEquals(ModelPick.EFFORTS + "max", ModelPick.efforts("max"))
  }

  @Test fun theModelInUseIsFoundWithOrWithoutItsProvider() {
    assertTrue(ModelPick.isCurrent("claude-sonnet-5-5", "claude-sonnet-5-5"))
    assertTrue(ModelPick.isCurrent("anthropic/claude-sonnet-5-5", "claude-sonnet-5-5"))
    assertFalse(ModelPick.isCurrent("claude-sonnet-5-5", "claude-haiku-5-5"))
    assertFalse(ModelPick.isCurrent("", "claude-haiku-5-5"))
  }

  // ── a conversation as text ─────────────────────────────────────────────────────

  @Test fun aSharedConversationSaysWhoWroteWhat() {
    val older = ThreadBlock("b1", 1.0, ThreadBlock.Kind.CHAT, "Yesterday", listOf(StoredMessage(Role.USER, "old question", 1.0), StoredMessage(Role.ASSISTANT, "old answer", 2.0)))
    val empty = ThreadBlock("b2", 3.0, ThreadBlock.Kind.CRON, "Nothing", emptyList())
    val text = ChatExport.text(
      "Dev", "Me", "Bezalel", listOf(older, empty),
      listOf(
        ChatMessage("u1", Role.USER, "and now?", reply = ReplyQuote("old answer\nsecond line", fromAgent = true)),
        ChatMessage("c1", Role.ASSISTANT, "model: x", commandOutput = true),
        ChatMessage("a1", Role.ASSISTANT, " new answer "),
        ChatMessage("a2", Role.ASSISTANT, ""),
      ),
    )
    assertEquals(
      "# Dev\n\n## Yesterday\n\nMe:\nold question\n\nBezalel:\nold answer\n\nMe:\n> old answer\nand now?\n\nBezalel:\nnew answer",
      text,
    )
  }

  // ── shared from another app ────────────────────────────────────────────────────

  private val photo = Uri.parse("content://media/1")
  private val pdf = Uri.parse("content://docs/2")
  private val types = mapOf(photo to "image/jpeg", pdf to "application/pdf")

  @Test fun aSharedPageKeepsItsTitleAndAddress() {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Release notes").putExtra(Intent.EXTRA_TEXT, "https://example.com/r")
    assertEquals(SharedContent("Release notes\nhttps://example.com/r"), SharedContent.from(i) { null })
    // A text that already starts with its subject is not said twice.
    val twice = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Hello").putExtra(Intent.EXTRA_TEXT, "Hello there")
    assertEquals("Hello there", SharedContent.from(twice) { null }!!.text)
  }

  @Test fun sharedStreamsAreSortedIntoPhotosAndFiles() {
    val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
      .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(photo, pdf, photo, Uri.parse("file:///data/data/other/secret")))
    val s = SharedContent.from(i) { types[it] }!!
    assertEquals(listOf(photo), s.photos)
    assertEquals(listOf(pdf), s.files)
    // One stream whose own type is unknown goes by the intent's.
    val one = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, photo)
    assertEquals(listOf(photo), SharedContent.from(one) { null }!!.photos)
  }

  @Test fun moreThanAMessageTakesIsLeftOut() {
    val many = (1..9).map { Uri.parse("content://media/$it") }
    val s = SharedContent.of(null, null, many, many)!!
    assertEquals(ImagePrep.MAX_PHOTOS, s.photos.size)
    assertEquals(FilePrep.MAX_FILES, s.files.size)
  }

  @Test fun anIntentThatSharesNothingIsNotAShare() {
    assertNull(SharedContent.from(null) { null })
    assertNull(SharedContent.from(Intent(Intent.ACTION_MAIN)) { null })
    assertNull(SharedContent.from(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "  ")) { null })
    assertNull(SharedContent.from(Intent(Intent.ACTION_SEND).setType("*/*").putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///sdcard/x"))) { null })
  }

  // ── app lock ───────────────────────────────────────────────────────────────────

  private fun prefs(name: String) = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(name, Context.MODE_PRIVATE)

  @Test fun anAppWithoutTheLockNeverLocks() {
    var now = 0L
    val lock = AppLock(prefs("lock-off")) { now }
    assertFalse(lock.locked.value)
    lock.onStop(); now += AppLock.GRACE_MS * 10; lock.onStart()
    assertFalse(lock.locked.value)
  }

  @Test fun theLockClosesAtStartAndAfterALongAbsenceOnly() {
    var now = 1_000L
    val p = prefs("lock-on")
    AppLock(p) { now }.enabled = true
    // A new process: locked from the start.
    val lock = AppLock(p) { now }
    assertTrue(lock.locked.value)
    lock.onStart()
    assertTrue(lock.locked.value)
    lock.unlocked()
    // A short trip (a photo picker) does not lock.
    lock.onStop(); now += AppLock.GRACE_MS - 1; lock.onStart()
    assertFalse(lock.locked.value)
    // Stopped twice before coming back (the unlock screen over a stopped app): the first leaving counts.
    lock.onStop(); now += AppLock.GRACE_MS / 2; lock.onStop(); now += AppLock.GRACE_MS / 2; lock.onStart()
    assertTrue(lock.locked.value)
    // Turned off: open again, and stays open.
    lock.enabled = false
    assertFalse(lock.locked.value)
    lock.onStop(); now += AppLock.GRACE_MS * 2; lock.onStart()
    assertFalse(lock.locked.value)
  }

  @Test fun turningTheLockOnLeavesTheOpenAppOpen() {
    val lock = AppLock(prefs("lock-turned-on")) { 0L }
    lock.enabled = true
    assertTrue(lock.enabled)
    assertFalse(lock.locked.value)
  }

  // ── connection check ───────────────────────────────────────────────────────────

  private val server = ServerConfig(name = "a1", baseUrl = "https://h", username = "u")

  @Test fun anOnlineServerPassesEveryStageItAnswered() {
    val ok = ConnectionCheck.steps(LinkState.Online(server, "0.23.4"), apiMs = 42, gatewayError = null)
    assertEquals(listOf(true, true, true, true), ok.map { it.ok })
    assertEquals("0.23.4", ok[0].detail)
    assertEquals("42 ms", ok[2].detail)
    val noSocket = ConnectionCheck.steps(LinkState.Online(server, "0.23.4"), apiMs = 42, gatewayError = "HTTP 403")
    assertEquals(CheckStep(CheckStep.Stage.GATEWAY, false, "HTTP 403"), noSocket.last())
    assertEquals(false, ConnectionCheck.steps(LinkState.Online(server, "0.23.4"), apiMs = null).first { it.stage == CheckStep.Stage.API }.ok)
  }

  @Test fun aFailedConnectStopsAtTheStageThatFailed() {
    val signIn = ConnectionCheck.steps(LinkState.Failed(server, "wrong", code = "auth_bad_credentials"))
    assertEquals(listOf(true, false, null, null), signIn.map { it.ok })
    val away = ConnectionCheck.steps(LinkState.Failed(server, "timeout", code = "unreachable"))
    assertEquals(listOf(false, null, null, null), away.map { it.ok })
    assertEquals(listOf(false, null, null, null), ConnectionCheck.steps(LinkState.Failed(server, "?")).map { it.ok })
    assertTrue(ConnectionCheck.steps(LinkState.Idle).isEmpty())
  }
}
