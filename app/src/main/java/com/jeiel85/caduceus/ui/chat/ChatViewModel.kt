package com.jeiel85.caduceus.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.model.ToolCall
import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.RpcEvent
import com.jeiel85.caduceus.data.net.ServerRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class ChatUiState(
  val title: String = "",
  val profile: String? = null,
  val model: String = "",
  val messages: List<ChatMessage> = emptyList(),
  val busy: Boolean = false,
  val thinking: Boolean = false,
  val status: String? = null,
  val approval: ApprovalRequest? = null,
  val connecting: Boolean = true,
  val reconnecting: Boolean = false,
  val error: String? = null,
)

/**
 * One conversation over the gateway socket. [storedSessionId] resumes an existing session
 * (`session.resume`); null starts one (`session.create`) under [profile].
 */
class ChatViewModel(
  private val connection: Connection,
  private var storedSessionId: String?,
  private val profile: String?,
  title: String = "",
) : ViewModel() {
  private val _state = MutableStateFlow(ChatUiState(profile = profile, title = title))
  val state: StateFlow<ChatUiState> = _state.asStateFlow()

  private var socket: HermesSocket? = null
  private var liveSid: String? = null
  private var listeners: Job? = null
  private var closedByUser = false

  init { viewModelScope.launch { open(initial = true) } }

  private suspend fun open(initial: Boolean) {
    _state.update { it.copy(connecting = initial, reconnecting = !initial, error = null) }
    val result = runCatching {
      val s = connection.socket()
      socket = s
      listen(s)
      val params = JSONObject().apply { profile?.let { put("profile", it) } }
      val res = if (storedSessionId != null) {
        s.call("session.resume", params.put("session_id", storedSessionId))
      } else {
        s.call("session.create", params)
      }
      liveSid = res.optString("session_id")
      res.optString("stored_session_id").ifEmpty { res.optString("resumed") }.ifEmpty { null }?.let { storedSessionId = it }
      val info = res.optJSONObject("info")
      val history = res.optJSONArray("messages")
      val msgs = if (history != null && (initial || _state.value.messages.isEmpty())) {
        (0 until history.length()).mapNotNull { i -> history.optJSONObject(i)?.let(::historyMessage) }
      } else _state.value.messages
      _state.update {
        it.copy(
          messages = msgs, model = info?.optString("model").orEmpty(),
          profile = info?.optString("profile_name")?.ifEmpty { null } ?: it.profile,
          connecting = false, reconnecting = false,
          busy = res.optBoolean("running") || res.optString("status") == "streaming",
        )
      }
    }
    result.onFailure { e -> _state.update { it.copy(connecting = false, reconnecting = false, error = e.message) } }
  }

  private fun listen(s: HermesSocket) {
    listeners?.cancel()
    listeners = viewModelScope.launch {
      launch { s.events.collect { ev -> if (ev.sessionId == liveSid || ev.sessionId.isEmpty()) onEvent(ev) } }
      launch { s.requests.collect(::onServerRequest) }
      launch {
        s.state.collect { st ->
          if (st == HermesSocket.State.CLOSED && !closedByUser) {
            delay(1500)
            open(initial = false)
          }
        }
      }
    }
  }

  fun send(text: String) {
    val sid = liveSid ?: return
    val trimmed = text.trim().ifEmpty { return }
    _state.update {
      it.copy(messages = it.messages + ChatMessage("u-${System.nanoTime()}", Role.USER, trimmed), busy = true, error = null)
    }
    viewModelScope.launch {
      runCatching { socket?.call("prompt.submit", JSONObject().put("session_id", sid).put("text", trimmed)) }
        .onFailure { e -> _state.update { it.copy(busy = false, error = e.message) } }
    }
  }

  fun stop() {
    val sid = liveSid ?: return
    viewModelScope.launch { runCatching { socket?.call("session.interrupt", JSONObject().put("session_id", sid)) } }
  }

  fun answerApproval(choice: String) {
    val req = _state.value.approval ?: return
    socket?.respond(req.requestId, JSONObject().put("choice", choice))
    _state.update { it.copy(approval = null) }
  }

  fun dismissError() = _state.update { it.copy(error = null) }

  private fun onServerRequest(req: ServerRequest) {
    val reqSid = req.params.optString("session_id")
    if (reqSid.isNotEmpty() && reqSid != liveSid) return
    if (req.method != "approval") {
      socket?.decline(req.id)
      return
    }
    val choices = req.params.optJSONArray("choices")?.let { a -> (0 until a.length()).map { a.getString(it) } }
      ?: listOf("once", "deny")
    _state.update {
      it.copy(
        approval = ApprovalRequest(
          requestId = req.id, sessionId = reqSid,
          command = req.params.optString("command"),
          description = req.params.optString("description").ifEmpty { req.params.optString("label") },
          choices = choices,
        ),
      )
    }
  }

  internal fun onEvent(ev: RpcEvent) {
    val p = ev.payload
    when (ev.type) {
      "message.start" -> _state.update { st ->
        st.copy(busy = true, messages = st.messages + ChatMessage("a-" + p.optString("turn_id", System.nanoTime().toString()), Role.ASSISTANT, "", streaming = true))
      }
      "message.delta" -> appendToStreaming(p.optString("text"))
      "thinking.delta", "reasoning.delta" -> _state.update { it.copy(thinking = p.optString("text").isNotEmpty()) }
      "tool.start" -> updateStreaming { m ->
        m.copy(tools = m.tools + ToolCall(p.optString("tool_id"), p.optString("name"), p.optString("preview").ifEmpty { p.optString("context") }, done = false))
      }
      "tool.complete" -> updateStreaming { m ->
        m.copy(tools = m.tools.map { t -> if (t.id == p.optString("tool_id")) t.copy(done = true, summary = p.optString("summary").ifEmpty { t.summary }) else t })
      }
      "message.complete" -> _state.update { st ->
        val finalText = p.optString("text")
        val failed = p.optString("status") == "error"
        val msgs = st.messages.toMutableList()
        val idx = msgs.indexOfLast { it.role == Role.ASSISTANT && it.streaming }
        if (idx >= 0) {
          msgs[idx] = msgs[idx].copy(text = finalText.ifEmpty { msgs[idx].text }, streaming = false)
        } else if (finalText.isNotEmpty()) {
          msgs += ChatMessage("a-${System.nanoTime()}", Role.ASSISTANT, finalText)
        }
        st.copy(messages = msgs, busy = false, thinking = false, status = null, error = if (failed) finalText else st.error)
      }
      "session.title" -> _state.update { it.copy(title = p.optString("title")) }
      "session.info" -> _state.update { it.copy(model = p.optString("model").ifEmpty { it.model }) }
      "status.update" -> _state.update { it.copy(status = p.optString("text").ifEmpty { null }) }
      "request.cancel" -> _state.update { st -> if (st.approval?.requestId == p.optString("id")) st.copy(approval = null) else st }
      "error" -> _state.update { it.copy(error = p.optString("message").ifEmpty { p.toString() }, busy = false) }
    }
  }

  private fun appendToStreaming(delta: String) {
    if (delta.isEmpty()) return
    updateStreaming { it.copy(text = it.text + delta) }
    _state.update { it.copy(thinking = false) }
  }

  private fun updateStreaming(transform: (ChatMessage) -> ChatMessage) = _state.update { st ->
    val msgs = st.messages.toMutableList()
    var idx = msgs.indexOfLast { it.role == Role.ASSISTANT && it.streaming }
    if (idx < 0) {
      msgs += ChatMessage("a-${System.nanoTime()}", Role.ASSISTANT, "", streaming = true)
      idx = msgs.lastIndex
    }
    msgs[idx] = transform(msgs[idx])
    st.copy(messages = msgs)
  }

  @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
  override fun onCleared() {
    closedByUser = true
    val sid = liveSid
    val s = socket
    if (sid != null && s != null) {
      // Frees the live gateway session; the transcript stays stored on the server.
      kotlinx.coroutines.GlobalScope.launch { withContext(NonCancellable) { runCatching { s.call("session.close", JSONObject().put("session_id", sid), 5_000) } } }
    }
  }

  companion object {
    internal fun historyMessage(o: JSONObject): ChatMessage? {
      val role = when (o.optString("role")) { "user" -> Role.USER; "assistant" -> Role.ASSISTANT; else -> return null }
      val text = o.optString("text").ifEmpty { o.optString("content") }
      if (text.isBlank()) return null
      return ChatMessage("h-" + o.optString("row_id", System.nanoTime().toString()), role, text)
    }
  }
}
