package com.jeiel85.caduceus.push

import android.content.Context
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.TokenSource
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.data.store.SecretBox
import com.jeiel85.caduceus.data.store.ServerStore
import com.jeiel85.caduceus.watch.ActivityCheck
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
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
import java.util.concurrent.ConcurrentHashMap

/** One-switch ntfy setup on the server (docs/DECISIONS.md D-017), against a Hermes v0.23.4 stand-in. */
@RunWith(RobolectricTestRunner::class)
class NtfySetupTest {
  private lateinit var server: MockWebServer
  /** Each profile's `.env`. */
  private val env = ConcurrentHashMap<String, MutableMap<String, String>>()
  /** Job id to (profile, deliver); a null deliver is left out of the JSON as an older server would. */
  private val jobs = java.util.Collections.synchronizedMap(linkedMapOf<String, Pair<String, String?>>())
  /** Keys `PUT /api/env` refuses (a managed install). */
  @Volatile private var locked = emptySet<String>()
  /** Job ids `PUT /api/cron/jobs/{id}` refuses. */
  @Volatile private var lockedJobs = emptySet<String>()
  /** The n-th `PUT /api/env` (1-based) answers 503, as a server going down midway. */
  @Volatile private var failPutNo = 0
  private var puts = 0
  /** The n-th `DELETE /api/env` (1-based) answers 503. */
  @Volatile private var failDeleteNo = 0
  private var deletes = 0
  /** Each profile's saved `hooks.outbound`. */
  private val outbound = ConcurrentHashMap<String, JSONArray>()
  /** Profiles whose `PUT /api/config` the server refuses (a managed install). */
  @Volatile private var lockedConfig = emptySet<String>()
  /** Writes seen: "env PUT writer NTFY_TOPIC", "cron w2 origin,ntfy:…", "config writer". */
  private val writes = java.util.Collections.synchronizedList(mutableListOf<String>())

  private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).addHeader("Content-Type", "application/json").setBody(body)

  @Before fun setUp() {
    env["default"] = mutableMapOf()
    env["writer"] = mutableMapOf()
    jobs["d1"] = "default" to "telegram"
    jobs["w1"] = "writer" to "origin"
    jobs["w2"] = "writer" to "local"
    jobs["w3"] = "writer" to null
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.requestUrl!!
        if (request.getHeader("Authorization") != "Bearer good-token" && url.encodedPath !in setOf("/api/status", "/api/auth/providers")) {
          return json("""{"detail":"Not authenticated"}""", 401)
        }
        val body = request.body.readUtf8().takeIf { it.isNotEmpty() }?.let(::JSONObject)
        return when {
          url.encodedPath == "/api/status" -> json("""{"version":"0.23.4","gateway_running":true}""")
          url.encodedPath == "/api/auth/providers" -> json("""{"providers":[{"name":"session-token","supports_password":false}]}""")
          url.encodedPath == "/api/profiles" -> json(JSONObject().put("profiles", JSONArray(env.keys.sorted().map { JSONObject().put("name", it) })).toString())
          url.encodedPath == "/api/env" && request.method == "GET" -> {
            val e = env[url.queryParameter("profile")] ?: return json("""{"detail":"Profile not found"}""", 404)
            json(JSONObject().apply {
              listOf("NTFY_TOPIC", "NTFY_SERVER_URL", "OPENROUTER_API_KEY").forEach { k -> put(k, JSONObject().put("is_set", e.containsKey(k))) }
            }.toString())
          }
          url.encodedPath == "/api/env" && request.method == "PUT" -> {
            val key = body!!.getString("key")
            if (++puts == failPutNo) return json("""{"detail":"Service Unavailable"}""", 503)
            if (key in locked) return json("""{"detail":"$key is managed by your administrator"}""", 400)
            env.getValue(body.getString("profile"))[key] = body.getString("value")
            writes += "env PUT ${body.getString("profile")} $key"
            json("""{"ok":true}""")
          }
          url.encodedPath == "/api/env" && request.method == "DELETE" -> {
            if (++deletes == failDeleteNo) return json("""{"detail":"Service Unavailable"}""", 503)
            val e = env.getValue(body!!.getString("profile"))
            if (e.remove(body.getString("key")) == null) return json("""{"detail":"not found in .env"}""", 404)
            writes += "env DELETE ${body.getString("profile")} ${body.getString("key")}"
            json("""{"ok":true}""")
          }
          url.encodedPath == "/api/config" && request.method == "GET" -> {
            val p = url.queryParameter("profile")
            if (env[p] == null) return json("""{"detail":"Profile not found"}""", 404)
            assertEquals("saved values, no defaults", "false", url.queryParameter("include_defaults"))
            json(JSONObject().put("model", "claude").put("hooks", JSONObject().apply { outbound[p]?.let { put("outbound", it) } }).toString())
          }
          url.encodedPath == "/api/config" && request.method == "PUT" -> {
            val p = body!!.getString("profile")
            assertEquals(p, url.queryParameter("profile"))
            if (p in lockedConfig) return json("""{"detail":"config is managed by your administrator"}""", 400)
            outbound[p] = body.getJSONObject("config").getJSONObject("hooks").getJSONArray("outbound")
            writes += "config $p"
            json("""{"ok":true}""")
          }
          url.encodedPath == "/api/cron/jobs" -> json(JSONArray(jobs.map { (id, v) ->
            JSONObject().put("id", id).put("name", id).put("profile_name", v.first).apply { v.second?.let { put("deliver", it) } }
          }).toString())
          url.encodedPath.startsWith("/api/cron/jobs/") && request.method == "PUT" -> {
            val id = url.pathSegments.last()
            val job = jobs[id] ?: return json("""{"detail":"Job not found"}""", 404)
            assertEquals("the job's own profile", job.first, url.queryParameter("profile"))
            if (id in lockedJobs) return json("""{"detail":"Cron job is locked"}""", 400)
            val d = body!!.getJSONObject("updates").getString("deliver").ifBlank { "local" }
            jobs[id] = job.first to d
            writes += "cron $id $d"
            json("{}")
          }
          else -> json("{}", 404)
        }
      }
    }
    server.start()
  }

  @After fun tearDown() = server.shutdown()

  private val api get() = HermesApi(OkHttpClient(), server.url("/"), object : TokenSource {
    override fun token() = "good-token"
    override fun invalidate() = Unit
  })
  private var inboxNo = 0
  private fun setup() = NtfySetup(api) { "hermes-in-test${++inboxNo}" }
  private val t1 = NtfyTarget("https://ntfy.sh", "upAAA")
  private fun deliver(id: String) = jobs.getValue(id).second

  @Test fun deliverTargetsKeepWhatIsThere() {
    assertEquals("telegram,ntfy:up1", DeliverTargets.edit("telegram", emptySet(), "ntfy:up1"))
    assertEquals("telegram, ntfy:up1 is already there", "telegram,ntfy:up1", DeliverTargets.edit("telegram, ntfy:up1", emptySet(), "ntfy:up1"))
    assertEquals("local,ntfy:up1", DeliverTargets.edit(null, emptySet(), "ntfy:up1"))
    assertEquals("local", DeliverTargets.edit("local,ntfy:up1", setOf("ntfy:up1"), null))
    assertEquals("telegram:123,origin,ntfy:up2", DeliverTargets.edit("telegram:123,ntfy:up1,origin", setOf("ntfy:up1"), "ntfy:up2"))
    assertEquals("someone else's ntfy target stays", "ntfy:mine,ntfy:up2", DeliverTargets.edit("ntfy:mine", setOf("ntfy:up1"), "ntfy:up2"))
  }

  @Test fun applyThenRemovePutsEverythingBack() {
    val rec = setup().apply(t1, null)
    assertEquals(mapOf("NTFY_SERVER_URL" to "https://ntfy.sh", "NTFY_TOPIC" to "hermes-in-test1"), env["default"])
    assertEquals("each profile its own random topic", "hermes-in-test2", env.getValue("writer")["NTFY_TOPIC"])
    assertEquals("telegram,ntfy:upAAA", deliver("d1"))
    assertEquals("origin,ntfy:upAAA", deliver("w1"))
    assertEquals("local,ntfy:upAAA", deliver("w2"))
    assertEquals("a job without targets is saved-only: kept in front", "local,ntfy:upAAA", deliver("w3"))
    assertEquals(setOf("default", "writer"), rec.ready)
    assertEquals(4, rec.jobs)
    assertFalse("the topic Hermes reads is not kept on the phone", rec.encode().contains("hermes-in-"))

    writes.clear()
    val again = setup().apply(t1, NtfyRecord.decode(rec.encode()))
    assertTrue("nothing to change the second time: $writes", writes.isEmpty())
    assertEquals(rec, again)

    assertNull("all of it is gone", setup().remove(again))
    assertEquals(listOf("telegram", "origin", "local", "local"), listOf("d1", "w1", "w2", "w3").map(::deliver))
    assertTrue(env.values.all { it.isEmpty() })
  }

  @Test fun aProfileWithItsOwnNtfyIsLeftAlone() {
    env["mail"] = mutableMapOf("NTFY_SERVER_URL" to "https://ntfy.example.org", "NTFY_TOPIC" to "users-topic")
    jobs["m1"] = "mail" to "telegram,ntfy:users-push"
    // Its own topic on ntfy.sh: only the server URL is added, the topic stays the user's.
    env["writer"] = mutableMapOf("NTFY_TOPIC" to "writers-own")
    val rec = setup().apply(t1, null)
    assertEquals(setOf("mail"), rec.skipped)
    assertEquals("telegram,ntfy:users-push", deliver("m1"))
    assertEquals(mapOf("NTFY_SERVER_URL" to "https://ntfy.example.org", "NTFY_TOPIC" to "users-topic"), env["mail"])
    assertEquals("writers-own", env.getValue("writer")["NTFY_TOPIC"])
    assertEquals(listOf("NTFY_SERVER_URL"), rec.written["writer"])
    assertEquals("origin,ntfy:upAAA", deliver("w1"))

    assertNull(setup().remove(rec))
    assertEquals("the user's own topic survives turning it off", mapOf("NTFY_TOPIC" to "writers-own"), env["writer"])
    assertEquals("telegram,ntfy:users-push", deliver("m1"))
  }

  @Test fun aRefusedKeyIsReportedAndItsJobsAreNotTouched() {
    locked = setOf("NTFY_TOPIC")
    val rec = setup().apply(t1, null)
    assertEquals(setOf("default", "writer"), rec.refused.keys)
    assertTrue(rec.refused.getValue("writer").contains("managed by your administrator"))
    assertTrue(rec.ready.isEmpty())
    assertEquals("origin", deliver("w1"))
    assertEquals(0, rec.jobs)

    // Unlocked later: the next pass finishes the job.
    locked = emptySet()
    val next = setup().apply(t1, rec)
    assertTrue(next.refused.isEmpty())
    assertEquals("origin,ntfy:upAAA", deliver("w1"))
    assertEquals(listOf("NTFY_SERVER_URL", "NTFY_TOPIC"), next.written["writer"])
  }

  @Test fun aNewEndpointMovesEveryJobToTheNewTopic() {
    val rec = setup().apply(t1, null)
    val moved = setup().apply(NtfyTarget("https://ntfy.sh", "upBBB"), rec)
    assertEquals("telegram,ntfy:upBBB", deliver("d1"))
    assertEquals("upBBB", moved.topic)
    assertTrue(moved.oldTopics.isEmpty())

    // Another ntfy server: the URL the app wrote follows, the topic Hermes reads stays.
    val topic = env.getValue("writer")["NTFY_TOPIC"]
    setup().apply(NtfyTarget("https://push.example.org", "upCCC"), moved)
    assertEquals("https://push.example.org", env.getValue("writer")["NTFY_SERVER_URL"])
    assertEquals(topic, env.getValue("writer")["NTFY_TOPIC"])
    assertEquals("origin,ntfy:upCCC", deliver("w1"))
  }

  @Test fun aJobTheServerWillNotChangeKeepsTheEnvInPlace() {
    val rec = setup().apply(t1, null)
    lockedJobs = setOf("w1")
    val left = setup().remove(rec)
    assertNotNull(left)
    assertEquals(1, left!!.failedJobs)
    assertEquals("the job still delivering to ntfy keeps working", "https://ntfy.sh", env.getValue("writer")["NTFY_SERVER_URL"])
    lockedJobs = emptySet()
    assertNull(setup().remove(left))
    assertEquals("origin", deliver("w1"))
  }

  @Test fun aServerThatStopsMidwayKeepsWhatWasWritten() {
    failPutNo = 2
    val e = runCatching { setup().apply(t1, null) }.exceptionOrNull()
    assertTrue(e is NtfySetup.Partial)
    val partial = (e as NtfySetup.Partial).record
    assertEquals("the URL written before the outage is the app's", listOf("NTFY_SERVER_URL"), partial.written["default"])
    assertEquals(setOf("default"), partial.unfinished)
    assertTrue("no job is pointed at ntfy before its profile is ready", partial.ready.isEmpty())
    assertEquals("origin", deliver("w1"))
    failPutNo = 0
    val rec = setup().apply(t1, partial)
    assertTrue("not mistaken for the user's own setup", rec.skipped.isEmpty())
    assertEquals(setOf("default", "writer"), rec.ready)
    assertNull(setup().remove(rec))
    assertTrue(env.values.all { it.isEmpty() })
  }

  @Test fun aRefusedServerMoveIsRetriedBeforeJobsMove() {
    val rec = setup().apply(t1, null)
    locked = setOf("NTFY_SERVER_URL")
    val moved = setup().apply(NtfyTarget("https://push.example.org", "upCCC"), rec)
    assertEquals(setOf("default", "writer"), moved.moving)
    assertTrue("no job is pointed at a topic on a server its profile does not post to", moved.ready.isEmpty())
    assertEquals("origin,ntfy:upAAA", deliver("w1"))

    // Saved and read back, then the lock is lifted: the URL moves first, then the jobs.
    locked = emptySet()
    val next = setup().apply(NtfyTarget("https://push.example.org", "upCCC"), NtfyRecord.decode(moved.encode()))
    assertEquals("https://push.example.org", env.getValue("writer")["NTFY_SERVER_URL"])
    assertTrue(next.moving.isEmpty())
    assertEquals("origin,ntfy:upCCC", deliver("w1"))
  }

  @Test fun anOutageWhileTakingItBackKeepsWhatIsAlreadyGone() {
    val rec = setup().apply(t1, null)
    failDeleteNo = 2
    val e = runCatching { setup().remove(rec) }.exceptionOrNull()
    assertTrue(e is NtfySetup.Partial)
    val partial = (e as NtfySetup.Partial).record
    assertEquals("default lost its topic before the outage", listOf("NTFY_SERVER_URL"), partial.written["default"])
    assertTrue(partial.unfinished.contains("default"))
    assertFalse(env.getValue("default").containsKey("NTFY_TOPIC"))

    // Switched back on before the clean-up finished: the profile is set up again, topic included.
    failDeleteNo = 0
    val again = setup().apply(t1, NtfyRecord.decode(partial.encode()))
    assertTrue(env.getValue("default").containsKey("NTFY_TOPIC"))
    assertEquals(setOf("default", "writer"), again.ready)
    assertEquals("telegram,ntfy:upAAA", deliver("d1"))
    assertNull(setup().remove(again))
    assertTrue(env.values.all { it.isEmpty() })
  }

  // ── NtfySync: the switch, saved servers and the 15-minute check ───────────────────────

  private object PlainBox : SecretBox {
    override fun seal(plain: String) = "p:$plain"
    override fun open(sealed: String) = sealed.removePrefix("p:")
  }

  private val app get() = RuntimeEnvironment.getApplication()
  private fun prefs(name: String) = app.getSharedPreferences(name + System.nanoTime(), Context.MODE_PRIVATE)

  private fun saved(): Pair<ServerStore, ServerConfig> {
    val st = ServerStore(prefs("s"), PlainBox)
    val srv = ServerConfig(id = "a1", name = "hermes-a1", baseUrl = server.url("/").toString(), username = "", auth = AuthKind.TOKEN)
    st.upsert(srv)
    st.putSecret(srv.id, Secret.SESSION_TOKEN, "good-token")
    return st to srv
  }

  @Test fun theSwitchSetsUpSavedServersAndTakesItBack() = runBlocking {
    val (st, srv) = saved()
    var target: NtfyTarget? = null
    val sync = NtfySync(prefs("n"), st, OkHttpClient(), live = null) { target }
    assertNull("undecided until the user or the first connect says", sync.enabled)
    assertFalse(sync.pending(srv))

    sync.setEnabled(true)
    assertFalse("nothing to do before ntfy hands out an endpoint", sync.pending(srv))
    target = t1
    assertTrue(sync.pending(srv))
    assertTrue(sync.syncAll())
    assertEquals("origin,ntfy:upAAA", deliver("w1"))
    assertEquals(4, sync.record(srv.id)!!.jobs)
    assertNull(sync.error(srv.id))

    sync.setEnabled(false)
    assertTrue(sync.pending(srv))
    assertFalse(sync.cleanedUp())
    assertTrue(sync.syncAll())
    assertEquals("origin", deliver("w1"))
    assertNull(sync.record(srv.id))
    assertTrue("the distributor can let the topic go now", sync.cleanedUp())
  }

  @Test fun anUnreachableServerIsRetriedAndSaysWhy() = runBlocking {
    val (st, srv) = saved()
    val dead = ServerConfig(id = "dead", name = "dead", baseUrl = "http://127.0.0.1:1/", username = "", auth = AuthKind.TOKEN)
    st.upsert(dead)
    st.putSecret(dead.id, Secret.SESSION_TOKEN, "t")
    val sync = NtfySync(prefs("n"), st, OkHttpClient(), live = null) { t1 }
    sync.setEnabled(true)
    assertFalse("one server is still to do", sync.syncAll())
    assertEquals("unreachable", sync.error(dead.id))
    assertNotNull(sync.record(srv.id))
    assertTrue(sync.pending(dead))
    assertFalse(sync.pending(srv))
  }

  @Test fun theFifteenMinuteCheckAddsNewJobs() = runBlocking {
    val (st, srv) = saved()
    val sync = NtfySync(prefs("n"), st, OkHttpClient(), live = null) { t1 }
    sync.setEnabled(true)
    sync.syncAll()
    jobs["w9"] = "writer" to "telegram"
    env["dev"] = mutableMapOf()
    jobs["v1"] = "dev" to "telegram"
    ActivityCheck(OkHttpClient(), st, live = null, prefs = prefs("b"), notify = { _, _, _, _ -> }, ntfy = sync::syncServer).run()
    assertEquals("a job created since gets the phone", "telegram,ntfy:upAAA", deliver("w9"))
    assertEquals("a new profile is set up first", "telegram,ntfy:upAAA", deliver("v1"))
    assertTrue(env.getValue("dev").containsKey("NTFY_TOPIC"))
    assertEquals(setOf("default", "writer", "dev"), sync.record(srv.id)!!.ready)
  }

  @Test fun upkeepWithoutCronAlertsStillAddsNewJobs() = runBlocking {
    val (st, srv) = saved()
    val sync = NtfySync(prefs("n"), st, OkHttpClient(), live = null) { t1 }
    sync.setEnabled(true)
    sync.syncAll()
    assertFalse("in step", sync.pending(srv))
    jobs["w9"] = "writer" to "telegram"
    assertTrue(sync.needsUpkeep())
    sync.syncAll(upkeep = true)
    assertEquals("telegram,ntfy:upAAA", deliver("w9"))

    sync.setEnabled(false)
    assertTrue("off with something left on the server", sync.needsUpkeep())
    sync.syncAll(upkeep = true)
    assertEquals("telegram", deliver("w9"))
    assertFalse("nothing left: the 15-minute pass is not kept for ntfy", sync.needsUpkeep())
  }

  private fun ours(profile: String): List<JSONObject> =
    (0 until (outbound[profile]?.length() ?: 0)).mapNotNull { outbound.getValue(profile).optJSONObject(it) }.filter { it.optString("name") == OutboundHooks.NAME }

  @Test fun chatAlertsAddOurHookToEveryProfileAndKeepTheUsersOwn() {
    val theirs = JSONObject().put("url", "https://example.org/hook").put("events", JSONArray(listOf("pre_tool_call"))).put("secret", "keep-me")
    outbound["writer"] = JSONArray().put(theirs)
    val rec = setup().apply(t1, null, hooks = true)
    assertEquals(setOf("default", "writer"), rec.hooks)
    assertTrue(rec.hooksOn)
    assertEquals("https://ntfy.sh/upAAA", rec.hookUrl)
    assertEquals(OutboundHooks.EVENTS, (0 until ours("default").single().getJSONArray("events").length()).map { ours("default").single().getJSONArray("events").getString(it) })
    assertEquals("https://ntfy.sh/upAAA", ours("writer").single().getString("url"))
    assertEquals("the user's own entry is untouched, ours is added after it", 2, outbound.getValue("writer").length())
    assertEquals(theirs.toString(), outbound.getValue("writer").getJSONObject(0).toString())

    writes.clear()
    val again = setup().apply(t1, NtfyRecord.decode(rec.encode()), hooks = true)
    assertTrue("nothing to write the second time: $writes", writes.none { it.startsWith("config") })
    assertEquals(rec, again)

    // Switched off: only our entry goes, the profile's own stays.
    val off = setup().apply(t1, again, hooks = false)
    assertTrue(off.hooks.isEmpty() && !off.hooksOn)
    assertTrue(ours("default").isEmpty() && ours("writer").isEmpty())
    assertEquals(theirs.toString(), outbound.getValue("writer").getJSONObject(0).toString())
    assertEquals(1, outbound.getValue("writer").length())
  }

  @Test fun aNewEndpointMovesTheHooksAndTurningOffRemovesThem() {
    val rec = setup().apply(t1, null, hooks = true)
    val moved = setup().apply(NtfyTarget("https://ntfy.sh", "upBBB"), rec, hooks = true)
    assertEquals("https://ntfy.sh/upBBB", ours("writer").single().getString("url"))
    assertEquals("replaced in place, not added twice", 1, outbound.getValue("writer").length())
    assertEquals("https://ntfy.sh/upBBB", moved.hookUrl)

    assertNull("all of it is gone", setup().remove(moved))
    assertTrue(ours("default").isEmpty() && ours("writer").isEmpty())
  }

  @Test fun aServerThatRefusesTheConfigIsReportedAndRetried() {
    lockedConfig = setOf("writer")
    val rec = setup().apply(t1, null, hooks = true)
    assertEquals(setOf("default"), rec.hooks)
    assertTrue(rec.hookRefused.getValue("writer").contains("managed by your administrator"))
    assertTrue("the cron setup went on", rec.jobs > 0)

    lockedConfig = emptySet()
    val next = setup().apply(t1, rec, hooks = true)
    assertEquals(setOf("default", "writer"), next.hooks)
    assertTrue(next.hookRefused.isEmpty())
  }

  @Test fun endpointHostsAreSplitIntoServerAndTopic() {
    assertEquals(NtfyTarget("https://ntfy.sh", "upX1"), NtfyTarget.from("https://ntfy.sh/upX1?up=1"))
    assertEquals("https://push.example.org/ntfy", NtfyTarget.from("https://push.example.org/ntfy/upX2?up=1")!!.server)
    assertEquals("https://ntfy.sh", "https://ntfy.sh/".toHttpUrl().newBuilder().encodedPath("/").build().toString().removeSuffix("/"))
  }
}
