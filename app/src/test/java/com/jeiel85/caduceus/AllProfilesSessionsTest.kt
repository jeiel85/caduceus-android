package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.net.TokenSource
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The chat list's "All" chip: `/api/sessions` without `profile` lists only the server's own
 * profile, so a research chat never showed there. Rows carry their owning profile, and rename,
 * delete and open act in that profile.
 */
@RunWith(RobolectricTestRunner::class)
class AllProfilesSessionsTest {
  private lateinit var server: MockWebServer
  private val seen = mutableListOf<RecordedRequest>()
  private var crossProfileRoute = true

  private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).addHeader("Content-Type", "application/json").setBody(body)

  @Before fun setUp() {
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        seen += request
        val url = request.requestUrl!!
        val profile = url.queryParameter("profile")
        return when (url.encodedPath) {
          "/api/profiles/sessions" -> if (!crossProfileRoute) json("""{"detail":"Not Found"}""", 404) else json(
            """{"sessions":[{"id":"r1","title":"Threads","started_at":30,"last_active":90,"profile":"research"},
               {"id":"d1","title":"Briefing","started_at":10,"last_active":50,"profile":"default"}],"total":7,"errors":[]}""",
          )
          "/api/sessions" -> json("""{"sessions":[{"id":"d1","started_at":10,"profile":"default"}],"total":1}""")
          "/api/profiles" -> json("""{"profiles":[{"name":"default","is_default":true},{"name":"research"}]}""")
          "/api/sessions/search" -> when (profile) {
            "default" -> json("""{"results":[{"session_id":"d1","snippet":"old hit","session_started":10,"profile":"default"}]}""")
            "research" -> json("""{"results":[{"session_id":"r1","snippet":"new hit","session_started":80}]}""")
            else -> json("""{"results":[]}""")
          }
          else -> json("""{"ok":true}""")
        }
      }
    }
    server.start()
  }

  @After fun tearDown() = server.shutdown()

  private fun api() = HermesApi(OkHttpClient(), server.url("/"), object : TokenSource {
    override fun token() = "t"
    override fun invalidate() {}
  })

  @Test fun allListsEveryProfileWithItsOwner() {
    val page = api().sessions(null, 50)
    assertEquals("/api/profiles/sessions", seen.last().requestUrl!!.encodedPath)
    assertEquals("all", seen.last().requestUrl!!.queryParameter("profile"))
    assertEquals(listOf("research", "default"), page.items.map { it.profile })
    assertEquals(7, page.total)
  }

  @Test fun oneProfileStillAsksForIt() {
    api().sessions("research", 50, offset = 50)
    val url = seen.last().requestUrl!!
    assertEquals("/api/sessions", url.encodedPath)
    assertEquals("research", url.queryParameter("profile"))
    assertEquals("50", url.queryParameter("offset"))
  }

  @Test fun olderServerWithoutTheCrossProfileListFallsBack() {
    crossProfileRoute = false
    val page = api().sessions(null, 50)
    assertEquals("/api/sessions", seen.last().requestUrl!!.encodedPath)
    assertEquals(listOf("d1"), page.items.map { it.id })
  }

  @Test fun searchAsksEachProfileAndKeepsTheOwner() {
    val page = api().sessions(null, 50, query = "hit")
    assertEquals(setOf("default", "research"), seen.filter { it.requestUrl!!.encodedPath == "/api/sessions/search" }.map { it.requestUrl!!.queryParameter("profile") }.toSet())
    assertEquals("newest first", listOf("r1", "d1"), page.items.map { it.id })
    assertEquals(listOf("research", "default"), page.items.map { it.profile })
    assertNull(page.total)
  }

  @Test fun renameAndDeleteActInTheOwningProfile() {
    api().renameSession("r1", "New", "research")
    assertEquals("research", JSONObject(seen.last().body.readUtf8()).getString("profile"))
    api().deleteSession("r1", "research")
    assertEquals("research", seen.last().requestUrl!!.queryParameter("profile"))
    api().deleteSession("d1", null)
    assertNull(seen.last().requestUrl!!.queryParameter("profile"))
  }
}
