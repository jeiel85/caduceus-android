package com.jeiel85.caduceus.data.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** `{"method":"event","params":{"type":…,"session_id":…,"payload":{…}}}` from the gateway. */
data class RpcEvent(val type: String, val sessionId: String, val payload: JSONObject)

/** A server→client request (e.g. `approval`) that must be answered with [HermesSocket.respond]. */
data class ServerRequest(val id: String, val method: String, val params: JSONObject)

class RpcException(message: String, val code: Int) : Exception(message)

/**
 * The `/api/ws` upgrade was answered with a plain HTTP response instead of 101. 401/403 mean the
 * ticket or token was refused; anything else usually means a proxy that does not pass WebSocket
 * upgrades through (nginx without `proxy_set_header Upgrade`, some tunnels and CDNs).
 */
class UpgradeRefused(val httpCode: Int) : Exception("WebSocket upgrade refused (HTTP $httpCode)") {
  val isAuth: Boolean get() = httpCode == 401 || httpCode == 403
  /** 4xx (but not 408/429) will fail the same way again; 5xx is usually a proxy whose backend is restarting. */
  val isFinal: Boolean get() = httpCode in 400..499 && httpCode != 408 && httpCode != 429
}

/**
 * The dashboard's `/api/ws` gateway: newline-free JSON-RPC 2.0 frames both ways, the same
 * protocol Hermes' own TUI and desktop app speak (tui_gateway/ws.py). After the upgrade the
 * server sends `gateway.ready`; we then declare `client.capabilities {server_requests:true}`
 * so approval prompts are sent to us instead of failing fast.
 */
class HermesSocket(private val http: OkHttpClient) {
  enum class State { IDLE, CONNECTING, READY, CLOSED }

  private val ids = AtomicLong(1)
  private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
  @Volatile private var ws: WebSocket? = null
  private val ready = CompletableDeferred<Unit>()

  private val _state = MutableStateFlow(State.IDLE)
  val state: StateFlow<State> = _state.asStateFlow()

  private val _events = MutableSharedFlow<RpcEvent>(extraBufferCapacity = 512, onBufferOverflow = BufferOverflow.DROP_OLDEST)
  val events: SharedFlow<RpcEvent> = _events.asSharedFlow()

  private val _requests = MutableSharedFlow<ServerRequest>(extraBufferCapacity = 32)
  val requests: SharedFlow<ServerRequest> = _requests.asSharedFlow()

  var closeReason: String? = null
    private set

  /** Set when the upgrade got an HTTP status instead of 101 (see [UpgradeRefused]). */
  @Volatile var upgradeCode: Int? = null
    private set

  /**
   * Opens the socket and waits for `gateway.ready`. [credential] is `ticket` (from
   * `POST /api/auth/ws-ticket`) or `token` (a deployment session token) with its value.
   */
  suspend fun connect(origin: HttpUrl, credential: Pair<String, String>?, proxyHeaders: Map<String, String> = emptyMap()) {
    _state.value = State.CONNECTING
    val wsUrl = origin.newBuilder().encodedPath("/api/ws").apply { credential?.let { addQueryParameter(it.first, it.second) } }
      .build().toString().replaceFirst("http", "ws")
    // OkHttp runs no network interceptors for WebSocket calls, so the proxy headers go on the
    // upgrade request itself; redirects are off so they cannot follow one to another origin.
    val request = Request.Builder().url(wsUrl).apply { proxyHeaders.forEach { (k, v) -> header(k, v) } }.build()
    val opened = http.newBuilder().followRedirects(false).followSslRedirects(false).build().newWebSocket(request, Listener())
    ws = opened
    try {
      withTimeout(20_000) { ready.await() }
    } catch (e: Throwable) {
      // No `gateway.ready` in time, or the caller went away: nobody keeps this socket, so it must not
      // stay open behind the caller's back (the ping keeps a silent one alive for good).
      opened.cancel()
      ws = null
      _state.value = State.CLOSED
      throw e
    }
    // Not a plain assignment: a socket that closed right after `gateway.ready` must stay CLOSED, or
    // Connection.socket() keeps handing out a dead one.
    _state.compareAndSet(State.CONNECTING, State.READY)
    runCatching { call("client.capabilities", JSONObject().put("server_requests", true)) }
  }

  suspend fun call(method: String, params: JSONObject = JSONObject(), timeoutMs: Long = 60_000): JSONObject {
    val id = ids.getAndIncrement().toString()
    val deferred = CompletableDeferred<JSONObject>()
    pending[id] = deferred
    val frame = JSONObject().put("jsonrpc", "2.0").put("id", id.toLong()).put("method", method).put("params", params)
    if (ws?.send(frame.toString()) != true) {
      pending.remove(id)
      throw RpcException("Not connected", -1)
    }
    return try {
      withTimeout(timeoutMs) { deferred.await() }
    } finally {
      pending.remove(id)
    }
  }

  /** Answers a [ServerRequest] (`{"id":<srq-id>,"result":{…}}`). */
  fun respond(requestId: String, result: JSONObject) {
    ws?.send(JSONObject().put("jsonrpc", "2.0").put("id", requestId).put("result", result).toString())
  }

  /** Tells the server we cannot show a request, so its waiter fails fast instead of timing out. */
  fun decline(requestId: String) {
    ws?.send(
      JSONObject().put("jsonrpc", "2.0").put("id", requestId)
        .put("error", JSONObject().put("code", -32601).put("message", "not supported by this client")).toString(),
    )
  }

  fun close() {
    ws?.close(1000, "bye")
    ws = null
    _state.value = State.CLOSED
  }

  /** Routes one inbound frame. Internal for tests. */
  internal fun dispatch(text: String) {
    val o = runCatching { JSONObject(text) }.getOrNull() ?: return
    val method = o.optString("method")
    when {
      method == "event" -> {
        val p = o.optJSONObject("params") ?: return
        val ev = RpcEvent(p.optString("type"), p.optString("session_id"), p.optJSONObject("payload") ?: JSONObject())
        if (ev.type == "gateway.ready") ready.complete(Unit)
        _events.tryEmit(ev)
      }
      method.isNotEmpty() && o.has("id") -> {
        _requests.tryEmit(ServerRequest(o.get("id").toString(), method, o.optJSONObject("params") ?: JSONObject()))
      }
      o.has("id") -> {
        val d = pending[o.get("id").toString()] ?: return
        val err = o.optJSONObject("error")
        if (err != null) d.completeExceptionally(RpcException(err.optString("message"), err.optInt("code")))
        else d.complete(o.optJSONObject("result") ?: JSONObject())
      }
    }
  }

  private inner class Listener : WebSocketListener() {
    override fun onMessage(webSocket: WebSocket, text: String) = dispatch(text)

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
      closeReason = reason.ifEmpty { "closed ($code)" }
      webSocket.close(code, null)
    }

    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = shutdown(reason.ifEmpty { "closed ($code)" })

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
      if (response != null && response.code != 101) upgradeCode = response.code
      shutdown(response?.let { "HTTP ${it.code}" } ?: (t.message ?: t.javaClass.simpleName))
    }
  }

  private fun shutdown(reason: String) {
    closeReason = reason
    _state.value = State.CLOSED
    if (!ready.isCompleted) ready.completeExceptionally(upgradeCode?.let(::UpgradeRefused) ?: RpcException("Connection failed: $reason", -1))
    pending.values.forEach { it.completeExceptionally(RpcException("Connection lost: $reason", -1)) }
    pending.clear()
  }
}
