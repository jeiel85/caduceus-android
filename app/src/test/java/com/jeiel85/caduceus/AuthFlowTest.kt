package com.jeiel85.caduceus

import com.jeiel85.caduceus.data.net.AuthException
import com.jeiel85.caduceus.data.net.AuthMode
import com.jeiel85.caduceus.data.net.HermesAuth
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.MessageDigest
import java.util.Base64

/**
 * Replays the Hermes v0.23.4 native sign-in contract (dashboard_auth/routes.py) on a fake server:
 * authorize sets a PKCE cookie and redirects, password-login needs that cookie and returns the
 * loopback `next` URL, token checks the S256 verifier.
 */
@RunWith(RobolectricTestRunner::class)
class AuthFlowTest {
  private lateinit var server: MockWebServer
  private var challenge = ""
  private var state = ""

  @Before fun setUp() {
    server = MockWebServer()
    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.requestUrl!!
        return when (url.encodedPath) {
          "/api/auth/providers" -> MockResponse().setBody("""{"providers":[{"name":"basic","display_name":"Username & Password","supports_password":true}]}""")
          "/auth/native/authorize" -> {
            challenge = url.queryParameter("code_challenge")!!
            state = url.queryParameter("state")!!
            assertEquals("S256", url.queryParameter("code_challenge_method"))
            assertEquals(HermesAuth.LOOPBACK_REDIRECT, url.queryParameter("redirect_uri"))
            MockResponse().setResponseCode(302).addHeader("Location", "/login").addHeader("Set-Cookie", "hermes_pkce=broker1; Path=/; HttpOnly")
          }
          "/auth/password-login" -> {
            if (request.getHeader("Cookie")?.contains("hermes_pkce=broker1") != true) return MockResponse().setResponseCode(400)
            val body = JSONObject(request.body.readUtf8())
            if (body.getString("password") != "pw") return MockResponse().setResponseCode(401)
            MockResponse().setBody(JSONObject().put("ok", true).put("next", "${HermesAuth.LOOPBACK_REDIRECT}?code=gw-code&state=$state").toString())
          }
          "/auth/native/token" -> {
            val body = JSONObject(request.body.readUtf8())
            val digest = MessageDigest.getInstance("SHA-256").digest(body.getString("code_verifier").toByteArray())
            val expected = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
            if (body.getString("code") != "gw-code" || expected != challenge) return MockResponse().setResponseCode(400)
            MockResponse().setBody("""{"access_token":"AT","refresh_token":"RT","token_type":"Bearer","expires_at":1900000000,"provider":"basic","user_id":"u"}""")
          }
          "/auth/native/refresh" -> MockResponse().setResponseCode(401).setBody("""{"error":"session_expired"}""")
          else -> MockResponse().setResponseCode(404)
        }
      }
    }
    server.start()
  }

  @After fun tearDown() = server.shutdown()

  @Test fun fullPasswordFlow() {
    val auth = HermesAuth(OkHttpClient())
    val origin = server.url("/")
    assertEquals(AuthMode.Password("basic", "Username & Password"), auth.authMode(origin))
    val t = auth.signIn(origin, "basic", "jeiel", "pw")
    assertEquals("AT", t.accessToken)
    assertEquals("RT", t.refreshToken)
    assertEquals(1900000000L, t.expiresAtEpochSec)
  }

  @Test fun wrongPasswordIsReported() {
    try {
      HermesAuth(OkHttpClient()).signIn(server.url("/"), "basic", "jeiel", "nope")
      fail("expected AuthException")
    } catch (e: AuthException) {
      assertEquals(AuthException.Kind.BAD_CREDENTIALS, e.kind)
    }
  }

  @Test fun expiredRefreshAsksForSignIn() {
    val auth = HermesAuth(OkHttpClient())
    val t = auth.signIn(server.url("/"), "basic", "jeiel", "pw")
    try {
      auth.refresh(server.url("/"), t)
      fail("expected AuthException")
    } catch (e: AuthException) {
      assertEquals(AuthException.Kind.EXPIRED, e.kind)
    }
  }

}
