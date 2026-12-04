package com.jeiel85.caduceus.data.net

import com.jeiel85.caduceus.data.model.*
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
      skillCount = it.optInt("skill_count"), description = it.optString("description"),
      displayName = it.optString("display_name").trim(), botTitle = it.optString("bot_title").trim(),
    )
  }

  /**
   * A session's messages with text, oldest first (tool steps and system rows dropped): the whole
   * transcript, read from the newest end in pages ([readTranscript]). Hermes' `limit` counts every
   * stored row, tool calls and their results included, so a fixed number of rows could hold only a
   * few of the messages a long Telegram chat or a tool-heavy run has.
   */
  fun sessionMessages(sessionId: String, profile: String?): List<StoredMessage> {
    val base = "/api/sessions/" + enc(sessionId) + "/messages?order=latest&limit=$TRANSCRIPT_PAGE" +
      if (profile.isNullOrBlank()) "" else "&profile=" + enc(profile)
    return readTranscript { offset -> get("$base&offset=$offset") }
  }

  /** File names in a folder on the Hermes host (`/api/fs/list`); empty when it is missing or unreadable. */
  fun listFiles(path: String): List<String> =
    JSONObject(get("/api/fs/list?path=" + enc(path))).optJSONArray("entries").objects()
      .filterNot { it.optBoolean("isDirectory") }.map { it.optString("name") }.filter { it.isNotEmpty() }

  /** A text file on the Hermes host (`/api/fs/read-text`); null when it does not exist (404). */
  fun readText(path: String): String? = try {
    JSONObject(get("/api/fs/read-text?path=" + enc(path))).optString("text")
  } catch (e: ApiException) {
    if (e.code == 404) null else throw e
  }

  /**
   * Recent sessions, [limit] (server max 100) from [offset]. A [query] uses `/api/sessions/search`,
   * which returns one unpaged list, so its [SessionPage.total] is null.
   *
   * No [profile] means every profile: `/api/sessions` without one lists only the profile the server
   * process runs as (default), so "All" uses the cross-profile `/api/profiles/sessions`, and a search
   * asks each profile (the search route has no all-profiles form).
   */
  fun sessions(profile: String?, limit: Int = 50, query: String? = null, offset: Int = 0, archived: Boolean = false, source: String? = null): SessionPage {
    // The archive is a list of its own (`archived=only`); a search already looks through both.
    val which = (if (archived) "&archived=only" else "") + if (source.isNullOrBlank()) "" else "&source=" + enc(source)
    if (profile.isNullOrBlank()) return if (query.isNullOrBlank()) allProfileSessions(limit, offset, which) else searchAllProfiles(query, limit)
    val path = (if (query.isNullOrBlank()) "/api/sessions?order=recent&limit=$limit&offset=$offset$which" else "/api/sessions/search?limit=$limit&q=" + enc(query)) +
      "&profile=" + enc(profile)
    return parseSessions(get(path), searched = !query.isNullOrBlank())
  }

  private fun allProfileSessions(limit: Int, offset: Int, which: String): SessionPage = try {
    parseSessions(get("/api/profiles/sessions?profile=all&order=recent&limit=$limit&offset=$offset$which"), searched = false)
  } catch (e: ApiException) {
    // A server without the cross-profile list: its own profile's sessions, as before.
    if (e.code != 404) throw e
    parseSessions(get("/api/sessions?order=recent&limit=$limit&offset=$offset$which"), searched = false)
  }

  /**
   * Pins or archives a session (`PATCH /api/sessions/{id}`, the route a rename uses); a null flag is left
   * as it is. [profile] owns the session.
   */
  fun setSessionFlags(id: String, profile: String?, pinned: Boolean? = null, archived: Boolean? = null) {
    val body = JSONObject().apply {
      pinned?.let { put("pinned", it) }
      archived?.let { put("archived", it) }
      if (!profile.isNullOrBlank()) put("profile", profile)
    }
    patch("/api/sessions/" + enc(id), body)
  }

  /**
   * The providers this profile is signed in to and their models (`GET /api/model/options`), for the
   * chat's model picker. Null on a server without the route (404).
   */
  fun modelOptions(profile: String?): ModelOptions? = try {
    parseModelOptions(get("/api/model/options" + if (profile.isNullOrBlank()) "" else "?profile=" + enc(profile)))
  } catch (e: ApiException) {
    if (e.code == 404) null else throw e
  }

  private fun searchAllProfiles(query: String, limit: Int): SessionPage {
    // One profile whose store cannot be searched must not hide what the others found.
    val found = profiles().map { p -> runCatching { sessions(p.name, limit, query).items.map { if (it.profile == null) it.copy(profile = p.name) else it } } }
    if (found.isNotEmpty() && found.all { it.isFailure }) throw found.first().exceptionOrNull()!!
    val hits = found.flatMap { it.getOrDefault(emptyList()) }
    return SessionPage(hits.distinctBy { it.key }.sortedByDescending { it.lastActiveEpochSec }.take(limit), null)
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
        deliver = it.optStringOrNull("deliver"),
      )
    }
  }

  /** Replaces a job's delivery targets (`PUT /api/cron/jobs/{id}`, only the `deliver` field). [profile] owns the job. */
  fun setCronDeliver(jobId: String, deliver: String, profile: String) {
    put("/api/cron/jobs/" + enc(jobId) + "?profile=" + enc(profile), JSONObject().put("updates", JSONObject().put("deliver", deliver)))
  }

  /**
   * Names set in a profile's `.env` (`GET /api/env?profile=`, `is_set`). Values never leave the
   * server: the route sends only redacted previews, and they are not read here.
   */
  fun envKeysSet(profile: String): Set<String> {
    val o = JSONObject(get("/api/env?profile=" + enc(profile)))
    return o.keys().asSequence().filter { o.optJSONObject(it)?.optBoolean("is_set") == true }.toSet()
  }

  /** Writes one key to a profile's `.env` (`PUT /api/env`); a locked or denied key is a 400 with the reason. */
  fun putEnv(key: String, value: String, profile: String) {
    put("/api/env", JSONObject().put("key", key).put("value", value).put("profile", profile))
  }

  /** Removes one key from a profile's `.env` (`DELETE /api/env`); false when it was not there (404). */
  fun deleteEnv(key: String, profile: String): Boolean = try {
    call(Request.Builder().url(url("/api/env")).delete(JSONObject().put("key", key).put("profile", profile).toString().toRequestBody(json)))
    true
  } catch (e: ApiException) {
    if (e.code == 404) false else throw e
  }

  /**
   * A picture the agent wrote on the server (`GET /api/media`, hermes_cli/web_routers/files.py): only
   * image types under Hermes' own images, screenshots and cache folders are served; anything else is
   * refused (403/415), which the caller shows as a file it cannot open.
   */
  fun media(path: String): ByteArray {
    val url = JSONObject(get("/api/media?path=" + enc(path))).optString("data_url")
    val comma = url.indexOf(',')
    if (!url.startsWith("data:") || comma < 0) throw ApiException("The server returned no image", 0)
    return android.util.Base64.decode(url.substring(comma + 1), android.util.Base64.DEFAULT)
  }

  /** Speech to text (`POST /api/audio/transcribe`); an empty string when nothing was heard. */
  fun transcribe(audio: ByteArray, mime: String, profile: String?): String {
    val dataUrl = "data:$mime;base64," + android.util.Base64.encodeToString(audio, android.util.Base64.NO_WRAP)
    val body = JSONObject().put("data_url", dataUrl).put("mime_type", mime)
    val q = if (profile.isNullOrBlank()) "" else "?profile=" + enc(profile)
    return JSONObject(post("/api/audio/transcribe$q", body)).optString("transcript").trim()
  }

  /**
   * `pause` / `resume` / `trigger`. [profile] owns the job: without it an older server acts on its own
   * profile's jobs only (a newer one takes it as a hint and finds the owner itself).
   */
  fun cronAction(jobId: String, action: String, profile: String? = null) {
    val q = if (profile.isNullOrBlank()) "" else "?profile=" + enc(profile)
    post("/api/cron/jobs/" + enc(jobId) + "/" + enc(action) + q, JSONObject())
  }

  /** Single-use 30 s ticket for the `/api/ws` upgrade (`POST /api/auth/ws-ticket`). */
  fun wsTicket(): String = JSONObject(post("/api/auth/ws-ticket", JSONObject())).getString("ticket")


  // ── management (dashboard parity, docs/DESIGN.md §3.6) ────────────────────────────

  fun usage(days: Int): Usage {
    val o = JSONObject(get("/api/analytics/usage?days=$days"))
    val t = o.optJSONObject("totals") ?: JSONObject()
    val actual = t.optDouble("total_actual_cost", 0.0)
    return Usage(
      totals = UsageTotals(
        days = o.optInt("period_days", days), inputTokens = t.optLong("total_input"), outputTokens = t.optLong("total_output"),
        cacheReadTokens = t.optLong("total_cache_read"),
        estimatedCost = if (actual > 0) actual else t.optDouble("total_estimated_cost", 0.0),
        sessions = t.optInt("total_sessions"), apiCalls = t.optInt("total_api_calls"),
      ),
      // ISO dates sort as text; the server's row order is not part of its contract.
      daily = o.optJSONArray("daily").objects().map {
        UsageDay(it.optString("day"), it.optLong("input_tokens") + it.optLong("output_tokens"), it.optDouble("estimated_cost", 0.0), it.optInt("sessions"))
      }.sortedBy { it.day },
      models = o.optJSONArray("by_model").objects().map {
        UsageModel(it.optString("model"), it.optLong("input_tokens") + it.optLong("output_tokens"), it.optDouble("estimated_cost", 0.0), it.optInt("sessions"))
      }.sortedByDescending { it.cost },
    )
  }

  fun systemStats(): SystemStats {
    val o = JSONObject(get("/api/system/stats"))
    val mem = o.optJSONObject("memory") ?: JSONObject()
    val disk = o.optJSONObject("disk") ?: JSONObject()
    return SystemStats(
      hermesVersion = o.optString("hermes_version"), os = (o.optString("os") + " " + o.optString("os_release")).trim(),
      arch = o.optString("arch"), cpuCount = o.optInt("cpu_count"), cpuPercent = o.optDouble("cpu_percent", 0.0),
      memUsed = mem.optLong("used"), memTotal = mem.optLong("total"), diskUsed = disk.optLong("used"), diskTotal = disk.optLong("total"),
      uptimeSeconds = o.optLong("uptime_seconds"),
      loadAvg = o.optJSONArray("load_avg")?.optDouble(0)?.takeUnless { it.isNaN() },
    )
  }

  fun updateCheck(): UpdateInfo {
    val o = JSONObject(get("/api/hermes/update/check"))
    return UpdateInfo(o.optString("current_version"), o.optBoolean("update_available"), o.optString("message"))
  }

  fun restartGateway() { post("/api/gateway/restart", JSONObject()) }

  fun platforms(): List<Platform> = JSONObject(get("/api/messaging/platforms")).optJSONArray("platforms").objects().map {
    Platform(
      it.optString("id"), it.optString("name").ifEmpty { it.optString("id") }, it.optBoolean("enabled"), it.optBoolean("configured"),
      it.optString("state"), it.optStringOrNull("error_message"),
    )
  }

  fun pairing(): Pairing {
    val o = JSONObject(get("/api/pairing"))
    return Pairing(
      pending = o.optJSONArray("pending").objects().map {
        PairingRequest(it.optString("platform"), it.optString("request_id"), it.optString("user_id"), it.optString("user_name"), it.optInt("age_minutes"))
      },
      approved = o.optJSONArray("approved").objects().map { PairedUser(it.optString("platform"), it.optString("user_id"), it.optString("user_name")) },
    )
  }

  fun approvePairing(r: PairingRequest) {
    post("/api/pairing/approve", JSONObject().put("platform", r.platform).put("request_id", r.requestId))
  }

  fun revokePairing(u: PairedUser) {
    post("/api/pairing/revoke", JSONObject().put("platform", u.platform).put("user_id", u.userId))
  }

  fun skills(profile: String?): List<Skill> {
    val body = get("/api/skills" + (profile?.let { "?profile=" + enc(it) } ?: ""))
    val arr = if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body).optJSONArray("skills")
    return arr.objects().map {
      Skill(it.optString("name"), it.optString("description"), it.optString("category"), it.optBoolean("enabled", true), it.optBoolean("locked"), it.optInt("usage"))
    }
  }

  fun setSkillEnabled(name: String, enabled: Boolean, profile: String?) {
    put("/api/skills/toggle", JSONObject().put("name", name).put("enabled", enabled).apply { profile?.let { put("profile", it) } })
  }

  fun mcpServers(): List<McpServer> = JSONObject(get("/api/mcp/servers")).optJSONArray("servers").objects().map {
    McpServer(
      it.optString("name"), it.optBoolean("enabled", true),
      it.optString("transport").ifEmpty { if (it.has("url")) "http" else "stdio" },
      it.optString("url").ifEmpty { it.optString("command") },
    )
  }

  fun setMcpEnabled(name: String, enabled: Boolean) {
    put("/api/mcp/servers/" + enc(name) + "/enabled", JSONObject().put("enabled", enabled))
  }

  fun logs(file: String, lines: Int, level: String?): List<String> {
    val q = "/api/logs?file=" + enc(file) + "&lines=$lines" + (level?.let { "&level=" + enc(it) } ?: "")
    return JSONObject(get(q)).optJSONArray("lines")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
  }

  /** [profile] owns the session; without it the server acts on its own profile's store only. */
  fun renameSession(id: String, title: String, profile: String?) {
    patch("/api/sessions/" + enc(id), JSONObject().put("title", title).apply { if (!profile.isNullOrBlank()) put("profile", profile) })
  }

  fun deleteSession(id: String, profile: String?) {
    val q = if (profile.isNullOrBlank()) "" else "?profile=" + enc(profile)
    call(Request.Builder().url(url("/api/sessions/" + enc(id) + q)).delete())
  }

  /** Newest first. [profile] owns the job (a hint: the server finds the owner itself when it is wrong). */
  fun cronRuns(jobId: String, limit: Int = 10, profile: String? = null): List<CronRun> {
    val q = "?limit=$limit" + if (profile.isNullOrBlank()) "" else "&profile=" + enc(profile)
    return JSONObject(get("/api/cron/jobs/" + enc(jobId) + "/runs" + q)).optJSONArray("runs").objects().map {
      CronRun(
        it.optString("id"), it.optDouble("started_at", 0.0), it.optString("end_reason"), it.optInt("message_count"),
        source = it.optString("source"), preview = it.optStringOrNull("preview").orEmpty(),
      )
    }
  }

  /**
   * What a session ended with: its latest assistant message that has text (tool-call steps have
   * none). Used for a finished cron run's result. [profile] owns the session.
   */
  fun lastReply(sessionId: String, profile: String?): String? {
    val q = "?order=latest&limit=$LAST_REPLY_WINDOW" + if (profile.isNullOrBlank()) "" else "&profile=" + enc(profile)
    return parseLastReply(get("/api/sessions/" + enc(sessionId) + "/messages" + q))
  }

  internal fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

  internal fun put(path: String, body: JSONObject): String =
    call(Request.Builder().url(url(path)).put(body.toString().toRequestBody(json)))

  internal fun patch(path: String, body: JSONObject): String =
    call(Request.Builder().url(url(path)).patch(body.toString().toRequestBody(json)))

  internal fun get(path: String): String = call(Request.Builder().url(url(path)).get())

  internal fun post(path: String, body: JSONObject): String =
    call(Request.Builder().url(url(path)).post(body.toString().toRequestBody(json)))

  /** DELETE with no body (the kanban plugin's task and link routes). */
  internal fun delete(path: String): String = call(Request.Builder().url(url(path)).delete())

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
      if (resp.code in 401..407 && ProxyHeaders.looksLikeProxy(resp, origin, text)) {
        throw LinkException("A proxy in front of Hermes refused the request (HTTP ${resp.code}).", "proxy_auth", resp.code.toString())
      }
      if (!resp.isSuccessful) {
        val detail = runCatching { JSONObject(text).optString("detail") }.getOrNull().orEmpty()
        throw ApiException(detail.ifEmpty { "HTTP ${resp.code}" }, resp.code)
      }
      return text
    }
  }
}

internal fun parseSessions(body: String, searched: Boolean): SessionPage {
  val root = if (body.trimStart().startsWith("[")) null else JSONObject(body)
  val arr = if (root == null) JSONArray(body) else root.optJSONArray("sessions") ?: root.optJSONArray("results")
  val items = arr.objects().map {
    val started = it.optDouble("started_at", it.optDouble("session_started", 0.0)).takeUnless { v -> v.isNaN() } ?: 0.0
    SessionSummary(
      id = it.optString("id").ifEmpty { it.optString("session_id") },
      title = it.optStringOrNull("title").orEmpty(),
      // A reply's stored text starts with its pointer (D-019); a list shows the user's words.
      preview = ReplyFormat.preview((it.optStringOrNull("preview") ?: it.optStringOrNull("snippet")).orEmpty()),
      startedAtEpochSec = started,
      messageCount = it.optInt("message_count"),
      source = it.optString("source"),
      lastActiveEpochSec = it.optDouble("last_active", 0.0).takeIf { a -> a > 0 } ?: started,
      pinned = it.optBoolean("pinned"),
      profile = it.optStringOrNull("profile"),
      archived = it.optBoolean("archived"),
    )
  }.filter { it.id.isNotEmpty() }
  val total = if (searched || root == null || !root.has("total")) null else root.optInt("total")
  return SessionPage(items, total)
}

/** `/api/model/options`: providers without a model to pick are left out. */
internal fun parseModelOptions(body: String): ModelOptions {
  val o = JSONObject(body)
  val providers = o.optJSONArray("providers").objects().mapNotNull { p ->
    val slug = p.optString("slug").ifEmpty { return@mapNotNull null }
    val models = p.optJSONArray("models")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optString(i).ifEmpty { null } } }.orEmpty()
    if (models.isEmpty()) null else ModelProvider(slug, p.optString("name").ifEmpty { slug }, models)
  }
  return ModelOptions(providers, o.optString("model"), o.optString("provider"))
}

/** The newest assistant row with text in a `/api/sessions/{id}/messages` page, or null. */
internal fun parseLastReply(body: String): String? =
  JSONObject(body).optJSONArray("messages").objects()
    .filter { it.optString("role") == "assistant" }
    .sortedBy { it.optLong("id") }
    .map { messageText(it.opt("content")).trim() }
    .lastOrNull { it.isNotEmpty() }

/** User and assistant rows with text, oldest first; a row without a timestamp gets 0. */
internal fun parseStoredMessages(body: String): List<StoredMessage> = storedMessages(JSONObject(body).optJSONArray("messages").objects())

/**
 * Pages of `/api/sessions/{id}/messages?order=latest` from the newest end: [page] gets the offset
 * (rows skipped from that end) and returns the body. Reading stops at a short page (Hermes projects
 * rows one to one, so a short page is the start of the transcript) or after [TRANSCRIPT_MAX_ROWS] rows.
 * A row written meanwhile shifts the next page by one; the row read twice is kept once (by id). A
 * page with nothing new (a server that ignores `offset`) ends the reading instead of asking again.
 */
internal fun readTranscript(page: (offset: Int) -> String): List<StoredMessage> {
  val rows = LinkedHashMap<String, JSONObject>()
  var offset = 0
  while (offset < TRANSCRIPT_MAX_ROWS) {
    val got = JSONObject(page(offset)).optJSONArray("messages").objects()
    val before = rows.size
    got.forEachIndexed { i, r -> rows[if (r.has("id")) "id:" + r.optLong("id") else "at:${offset + i}"] = r }
    offset += got.size
    if (got.size < TRANSCRIPT_PAGE || rows.size == before) break
  }
  return storedMessages(rows.values)
}

private fun storedMessages(rows: Collection<JSONObject>): List<StoredMessage> =
  rows.sortedBy { it.optLong("id") }
    .mapNotNull {
      val role = when (it.optString("role")) { "user" -> Role.USER; "assistant" -> Role.ASSISTANT; else -> return@mapNotNull null }
      // Hermes' own transcript view: `hidden` rows are recovery scaffolding ("[System: …]"), and
      // `display_content` is what the user typed or reads (a steer, a vetoed prompt, a compaction summary).
      if (it.optString("display_kind") == "hidden") return@mapNotNull null
      val shown = it.optStringOrNull("display_content") ?: messageText(it.opt("content"))
      val text = userVisible(shown, role == Role.USER).trim().ifEmpty { return@mapNotNull null }
      StoredMessage(role, text, it.optDouble("timestamp", 0.0).takeUnless { t -> t.isNaN() } ?: 0.0)
    }

/** Rows asked for per transcript page (Hermes caps a page at 500). */
internal const val TRANSCRIPT_PAGE = 200

/**
 * Most rows read for one session (ten pages). The longest transcript on hermes-a1 had 216 rows on
 * 2026-12-03; past this cap the oldest part of a session is not shown.
 */
internal const val TRANSCRIPT_MAX_ROWS = 2000

/**
 * A user row that carried a photo holds Hermes' marker `[User attached image: name]` (tui_gateway
 * `image.attach_bytes`); the chat shows a camera instead of the file name.
 */
internal fun userVisible(text: String, user: Boolean): String =
  if (user) text.replace(ATTACHED_IMAGE, "\uD83D\uDCF7") else text

private val ATTACHED_IMAGE = Regex("""\[User attached image: [^\]\n]*]""")

/** Stored content is a string, or structured parts whose text parts are kept. */
private fun messageText(content: Any?): String = when (content) {
  is String -> content
  is JSONArray -> content.objects().mapNotNull { p -> p.optStringOrNull("text") }.joinToString("\n")
  else -> ""
}

/** Rows read for [HermesApi.lastReply]: enough to step over the tool calls a run ends with. */
private const val LAST_REPLY_WINDOW = 20

internal fun JSONArray?.objects(): List<JSONObject> =
  if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun JSONObject.optStringOrNull(key: String): String? =
  if (isNull(key)) null else optString(key).takeUnless { it.isEmpty() || it == "null" }
