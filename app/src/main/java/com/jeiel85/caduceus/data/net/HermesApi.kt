package com.jeiel85.caduceus.data.net

import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.PlatformState
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.ServerStatus
import com.jeiel85.caduceus.data.model.SessionSummary
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class ApiException(message: String, val code: Int) : Exception(message)

/** Supplies a bearer token; [invalidate] is called once on a 401 so the next [token] refreshes. */
interface TokenSource {
  fun token(): String?
  fun invalidate()
}

/** Thin client for the dashboard REST routes (hermes_cli/web_routers). Blocking: call from Dispatchers.IO. */
class HermesApi(private val http: OkHttpClient, private val origin: HttpUrl, private val tokens: TokenSource) {
  private val json = "application/json".toMediaType()

  fun status(): ServerStatus {
    val o = JSONObject(get("/api/status"))
    val platforms = o.optJSONObject("gateway_platforms")
    return ServerStatus(
      version = o.optString("version"),
      gatewayRunning = o.optBoolean("gateway_running"),
      gatewayState = o.optString("gateway_state"),
      platforms = platforms?.keys()?.asSequence()?.map { k ->
        val p = platforms.getJSONObject(k)
        PlatformState(k, p.optString("state"), p.optBoolean("needs_attention"))
      }?.sortedBy { it.name }?.toList() ?: emptyList(),
    )
  }

  fun profiles(): List<Profile> = JSONObject(get("/api/profiles")).optJSONArray("profiles").objects().map {
    Profile(
      name = it.optString("name"), model = it.optString("model"), provider = it.optString("provider"),
      isDefault = it.optBoolean("is_default"), gatewayRunning = it.optBoolean("gateway_running"),
      skillCount = it.optInt("skill_count"), description = it.optString("description").ifEmpty { it.optString("bot_title") },
    )
  }

  fun sessions(profile: String?, limit: Int = 50, query: String? = null): List<SessionSummary> {
    val path = buildString {
      append(if (query.isNullOrBlank()) "/api/sessions?order=recent&limit=$limit" else "/api/sessions/search?limit=$limit&q=" + java.net.URLEncoder.encode(query, "UTF-8"))
      if (!profile.isNullOrBlank()) append("&profile=").append(java.net.URLEncoder.encode(profile, "UTF-8"))
    }
    val body = get(path)
    val arr = if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body).optJSONArray("sessions") ?: JSONObject(body).optJSONArray("results")
    return arr.objects().map {
      SessionSummary(
        id = it.optString("id").ifEmpty { it.optString("session_id") },
        title = it.optString("title").takeUnless { t -> t == "null" }.orEmpty(),
        preview = it.optString("preview").takeUnless { t -> t == "null" }.orEmpty(),
        startedAtEpochSec = it.optDouble("started_at", 0.0),
        messageCount = it.optInt("message_count"),
        source = it.optString("source"),
      )
    }.filter { it.id.isNotEmpty() }
  }

  fun cronJobs(): List<CronJob> {
    val body = get("/api/cron/jobs")
    val arr = if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body).optJSONArray("jobs")
    return arr.objects().map {
      CronJob(
        id = it.optString("id"), name = it.optString("name"),
        scheduleDisplay = it.optString("schedule_display").ifEmpty { it.opt("schedule")?.toString().orEmpty() },
        enabled = it.optBoolean("enabled", true),
        paused = !it.isNull("paused_at") || it.optString("state") == "paused",
        profile = it.optString("profile_name").ifEmpty { it.optString("profile") }.ifEmpty { "default" },
        lastStatus = it.optStringOrNull("last_status"), lastRunAt = it.optStringOrNull("last_run_at"),
        nextRunAt = it.optStringOrNull("next_run_at"), lastError = it.optStringOrNull("last_error"),
        prompt = it.optString("prompt"),
      )
    }
  }

  fun cronAction(jobId: String, action: String) { post("/api/cron/jobs/$jobId/$action", JSONObject()) }

  /** Single-use 30 s ticket for the `/api/ws` upgrade (`POST /api/auth/ws-ticket`). */
  fun wsTicket(): String = JSONObject(post("/api/auth/ws-ticket", JSONObject())).getString("ticket")

  private fun get(path: String): String = call(Request.Builder().url(url(path)).get())

  private fun post(path: String, body: JSONObject): String =
    call(Request.Builder().url(url(path)).post(body.toString().toRequestBody(json)))

  private fun url(path: String): HttpUrl = origin.resolve(path) ?: throw ApiException("Bad path $path", 0)

  private fun call(builder: Request.Builder, retried: Boolean = false): String {
    val token = tokens.token()
    val req = builder.apply { if (token != null) header("Authorization", "Bearer $token") else removeHeader("Authorization") }.build()
    http.newCall(req).execute().use { resp ->
      if (resp.code == 401 && !retried && token != null) {
        tokens.invalidate()
        return call(builder, retried = true)
      }
      val text = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        val detail = runCatching { JSONObject(text).optString("detail") }.getOrNull().orEmpty()
        throw ApiException(detail.ifEmpty { "HTTP ${resp.code}" }, resp.code)
      }
      return text
    }
  }
}

internal fun JSONArray?.objects(): List<JSONObject> =
  if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun JSONObject.optStringOrNull(key: String): String? =
  if (isNull(key)) null else optString(key).takeUnless { it.isEmpty() || it == "null" }
