package com.jeiel85.caduceus.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.model.ApprovalRequest
import com.jeiel85.caduceus.data.model.ChatMessage
import com.jeiel85.caduceus.data.model.ClarifyQuestion
import com.jeiel85.caduceus.data.model.ClarifyRequest
import com.jeiel85.caduceus.data.model.LinkGap
import com.jeiel85.caduceus.data.model.ReplyQuote
import com.jeiel85.caduceus.data.model.Role
import com.jeiel85.caduceus.data.net.ReplyFormat
import com.jeiel85.caduceus.data.model.ToolCall
import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.RpcException
import com.jeiel85.caduceus.data.net.RpcEvent
import com.jeiel85.caduceus.data.net.ServerRequest
import com.jeiel85.caduceus.data.net.UpgradeRefused
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

data class ChatUiState(
  val title: String = "",
  /** The stored session id once the server named it (a new chat learns it from `session.create`). */
  val storedId: String? = null,
  val profile: String? = null,
  val model: String = "",
  val messages: List<ChatMessage> = emptyList(),
  val busy: Boolean = false,
  val thinking: Boolean = false,
  val status: String? = null,
  val approval: ApprovalRequest? = null,
  /** Approvals that came while [approval] was still unanswered, oldest first (tools can run side by side). */
  val approvalsBehind: List<ApprovalRequest> = emptyList(),
  val clarify: ClarifyRequest? = null,
  val connecting: Boolean = true,
  val reconnecting: Boolean = false,
  /** Failed reconnect attempts in a row (shown so a long outage does not look stuck). */
  val reconnectAttempt: Int = 0,
  val error: String? = null,
  /**
   * Set when trying again would only fail the same way, so the chat stops reconnecting by itself:
   * `ws_blocked` / `ws_auth` (the gateway upgrade was refused), [ChatViewModel.KANBAN_OWNED] (the
   * session is a kanban worker's run, shown read-only), [ChatViewModel.RESUME_REFUSED] (Hermes
   * refused to resume it, e.g. too long; [error] holds its reason). The UI explains these.
   */
  val errorCode: String? = null,
  /** In a bot's conversation: the first row of each block that arrived while open → that block, for its label (D-023). */
  val arrivalLabels: Map<String, ThreadBlock> = emptyMap(),
  /** Words a command put back for the message box (`/undo`); the screen takes them once. */
  val prefill: String? = null,
  /** The model sheet (docs/DECISIONS.md D-028). */
  val picker: ModelPickerState = ModelPickerState(),
)

/** The approvals of a chat as a line: one is asked at a time and none is dropped for a newer one. */
internal object ApprovalLine {
  /** [req] joins at the end; one already known (a reconnect repeats it) keeps its place with its new words. */
  fun joined(s: ChatUiState, req: ApprovalRequest): ChatUiState = when {
    s.approval == null || s.approval.requestId == req.requestId -> s.copy(approval = req)
    s.approvalsBehind.any { it.requestId == req.requestId } -> s.copy(approvalsBehind = s.approvalsBehind.map { if (it.requestId == req.requestId) req else it })
    else -> s.copy(approvalsBehind = s.approvalsBehind + req)
  }

  /** [id] was answered or taken back: the next in line moves up when it was the one being asked. */
  fun without(s: ChatUiState, id: String): ChatUiState = kept(s) { it != id }

  /** Only those the server still waits for. */
  fun kept(s: ChatUiState, keep: (String) -> Boolean): ChatUiState {
    val line = all(s).filter { keep(it.requestId) }
    return s.copy(approval = line.firstOrNull(), approvalsBehind = line.drop(1))
  }

  fun has(s: ChatUiState, id: String): Boolean = all(s).any { it.requestId == id }

  fun all(s: ChatUiState): List<ApprovalRequest> = listOfNotNull(s.approval) + s.approvalsBehind
}

/** A user's pick made outside the chat screen — from a notification action. */
data class InputAction(val requestId: String, val choice: String)

/** Shows that the agent is waiting for the user, or finished a reply, while the app is in the background. */
interface InputAlerts {
  fun approval(req: ApprovalRequest, chatTitle: String)
  fun clarify(req: ClarifyRequest, chatTitle: String)
  fun clear(requestId: String)
  /** [sessionId]: the stored session to open on tap (null before the server named it). */
  fun replied(sessionId: String?, profile: String?, chatTitle: String, text: String, failed: Boolean)
  fun clearReply(sessionId: String)
}

/**
 * One conversation over the gateway socket. [storedSessionId] resumes an existing session
 * (`session.resume`); null starts one (`session.create`) under [profile].
 */
class ChatViewModel(
  private val connection: Connection,
  private var storedSessionId: String?,
  private val profile: String?,
  title: String = "",
  private val alerts: InputAlerts? = null,
  private val foreground: StateFlow<Boolean> = MutableStateFlow(true),
  actions: Flow<InputAction> = emptyFlow(),
  /** A cron run being continued: its first user message is Hermes' scheduling prompt, not the user's words. */
  private val hidePrompt: Boolean = false,
  private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
  private val _state = MutableStateFlow(ChatUiState(profile = profile, title = title, storedId = storedSessionId))
  val state: StateFlow<ChatUiState> = _state.asStateFlow()

  private var socket: HermesSocket? = null
  private var liveSid: String? = null
  private var arrivals: List<ThreadBlock> = emptyList()
  /** Blocks newer than this session's last activity that came before it was opened (D-033): after its transcript, in time order. */
  private var afterLive: List<ThreadBlock> = emptyList()
  /** The session's own transcript was read (arrival rows alone do not count). */
  private var transcriptLoaded = false
  /** Prompts an older Hermes refused while a turn ran ("session busy"); sent in order once the turn ends. */
  private val held = ArrayDeque<Pair<String, String>>()
  /** The running turn was redirected by a message sent into it: its answer goes on below that message. */
  private var redirected = false
  private var listeners: Job? = null
  /** Follows the live session's turns for [LiveSessions] (outlives this view model until its close is decided). */
  private var tracker: Job? = null
  private var retryJob: Job? = null
  private var attempt = 0
  private var closedByUser = false
  /** True while [open] runs (on the main thread), so "retry now" cannot start a second resume. */
  private var opening = false
  /** When the socket last dropped and no reconnect has succeeded since (epoch ms); null while connected. */
  private var downAtMs: Long? = null
  /** A reply was being written when it dropped. */
  private var downBusy = false
  /** The user had the app in front at some point of the outage. */
  private var downSeen = false

  init {
    viewModelScope.launch { open(initial = true) }
    viewModelScope.launch {
      actions.collect { a -> answerApproval(a.requestId, a.choice) }
    }
    viewModelScope.launch {
      // Back in the app: the cards are on screen, so the notifications are no longer needed.
      foreground.collect { fg ->
        if (fg) {
          if (downAtMs != null) downSeen = true
          pendingRequestIds().forEach { alerts?.clear(it) }
          storedSessionId?.let { alerts?.clearReply(it) }
        }
      }
    }
  }

  private fun pendingRequestIds() = ApprovalLine.all(_state.value).map { it.requestId } + listOfNotNull(_state.value.clarify?.requestId)

  private suspend fun open(initial: Boolean) {
    if (opening) return
    opening = true
    try { openOnce(initial) } finally { opening = false }
  }

  private suspend fun openOnce(initial: Boolean) {
    _state.update { it.copy(connecting = initial && it.messages.isEmpty(), reconnecting = !initial, error = null, errorCode = null) }
    val result = runCatching {
      val s = connection.socket()
      socket = s
      listen(s)
      val params = JSONObject().apply { profile?.let { put("profile", it) } }
      val resuming = storedSessionId
      // Held before the resume stops counting as opening, so a left chat's deferred close spares it (D-031).
      val res = LiveSessions.open(resuming, call = {
        if (resuming != null) s.call("session.resume", params.put("session_id", resuming)) else s.call("session.create", params)
      }) { r -> holdLive(r.optString("session_id"), s) }
      res.optString("stored_session_id").ifEmpty { res.optString("resumed") }.ifEmpty { null }?.let { storedSessionId = it }
      val info = res.optJSONObject("info")
      val history = res.optJSONArray("messages")
      // Arrivals (D-023) may already fill the list: whether the transcript itself was read is tracked apart.
      val msgs = if (history != null && (initial || !transcriptLoaded)) {
        (0 until history.length()).mapNotNull { i -> history.optJSONObject(i)?.let(::historyMessage) }
          .let { if (hidePrompt) cronReport(withoutPrompt(it)) else it }
      } else _state.value.messages
      val running = res.optBoolean("running") || res.optString("status") == "streaming"
      liveSid?.let { LiveSessions.turn(it).value = running }
      // The turn ended while the socket was down: its `message.complete` never came, so the reply left
      // mid-stream is closed here, with the stored answer when the resume brought the transcript.
      val settled = if (running) msgs else settleStreaming(msgs, history?.let(::lastAnswer))
      _state.update {
        it.copy(
          messages = BotThread.placeArrivals(settled, arrivals, afterLive), storedId = storedSessionId, model = info?.optString("model").orEmpty().ifEmpty { it.model },
          profile = info?.optString("profile_name")?.ifEmpty { null } ?: it.profile,
          connecting = false, reconnecting = false, reconnectAttempt = 0,
          busy = running, thinking = it.thinking && running, status = if (running) it.status else null,
        )
      }
      // Questions still waiting from before a reconnect come back with the resume (tui_gateway/server_requests.py).
      // What is not among them was answered elsewhere or ran out of time meanwhile: it is no longer asked.
      res.optJSONArray("open_requests")?.let { open ->
        val ids = open.objectsOrEmpty().map { it.opt("id").toString() }.toSet()
        pendingRequestIds().filter { it !in ids }.forEach { alerts?.clear(it) }
        _state.update { st -> ApprovalLine.kept(st) { it in ids }.copy(clarify = st.clarify?.takeIf { it.requestId in ids }) }
      }
      res.optJSONArray("open_requests").objectsOrEmpty().forEach { r ->
        onServerRequest(ServerRequest(r.opt("id").toString(), r.optString("method"), r.optJSONObject("params") ?: JSONObject()))
      }
      if (history != null) transcriptLoaded = true
      if (!running) drainHeld()
      attempt = 0
      linkBack()
    }
    result.onFailure { e ->
      // A chat that was live and cannot get its session back is down too (the socket may never have reported closing).
      if (!initial && transcriptLoaded) linkDown()
      val code = finalCode(e)
      // Its transcript can still be read: shown without a live session (nothing can be sent into it).
      val readOnly = if (code == KANBAN_OWNED && !transcriptLoaded) storedTranscript()?.let { BotThread.placeArrivals(it, arrivals, afterLive) } else null
      _state.update {
        it.copy(
          connecting = false, reconnecting = false, error = e.message, errorCode = code, reconnectAttempt = attempt,
          messages = readOnly ?: it.messages,
        )
      }
      scheduleReconnect()
    }
  }

  /** The socket dropped while the chat was open (not closed by leaving it). */
  private fun linkDown() {
    if (downAtMs != null) return
    downAtMs = clock()
    downBusy = _state.value.busy
    downSeen = foreground.value
  }

  /**
   * Connected again after [linkDown]: the chat says so with a line (D-029) when the user would
   * otherwise not know: a reply was being written, or the outage lasted [MIN_GAP_MS] while the app was
   * in front (a server restart, not a phone that dozed in the background).
   */
  private fun linkBack() {
    val down = downAtMs ?: return
    downAtMs = null
    val gap = linkGap(down, clock(), downBusy, downSeen) ?: return
    _state.update { it.copy(messages = it.messages + ChatMessage("link-$down", Role.SYSTEM, "", linkGap = gap)) }
  }

  /** The stored session's messages over REST, or null when they cannot be read. */
  private suspend fun storedTranscript(): List<ChatMessage>? {
    val id = storedSessionId ?: return null
    val api = connection.api ?: return null
    return runCatching { withContext(Dispatchers.IO) { api.sessionMessages(id, profile) } }.getOrNull()
      ?.mapIndexed { i, m ->
        val (reply, words) = if (m.role == Role.USER) ReplyFormat.parse(m.text) else null to m.text
        ChatMessage("r-$i", m.role, words, reply = reply)
      }
  }

  /** Tries again after [backoffMs]; a refused upgrade is not retried by itself (it would only fail the same way). */
  private fun scheduleReconnect() {
    if (closedByUser || retryJob?.isActive == true || _state.value.errorCode != null) return
    val wait = backoffMs(attempt++)
    retryJob = viewModelScope.launch {
      _state.update { it.copy(reconnecting = true, reconnectAttempt = attempt) }
      delay(wait)
      retryJob = null
      open(initial = false)
    }
  }

  /**
   * What reached the bot while its conversation is open ([ThreadViewModel]): placed among this
   * chat's messages, at the end when new, and kept there across a reconnect.
   */
  fun showArrivals(blocks: List<ThreadBlock>, history: List<ThreadBlock> = emptyList()) {
    if (blocks == arrivals && history == afterLive) return
    arrivals = blocks
    afterLive = history
    _state.update { it.copy(messages = BotThread.placeArrivals(it.messages, blocks, history), arrivalLabels = BotThread.arrivalLabels(history + blocks)) }
  }

  /** The banner's "retry now". */
  fun retryNow() {
    if (opening) return
    retryJob?.cancel()
    retryJob = null
    attempt = 0
    viewModelScope.launch { open(initial = false) }
  }

  private fun listen(s: HermesSocket) {
    listeners?.cancel()
    listeners = viewModelScope.launch {
      launch { s.events.collect { ev -> if (ev.sessionId == liveSid || ev.sessionId.isEmpty()) onEvent(ev) } }
      launch { s.requests.collect(::onServerRequest) }
      launch {
        s.state.collect { st ->
          if (st == HermesSocket.State.CLOSED && !closedByUser) {
            linkDown()
            scheduleReconnect()
          }
        }
      }
    }
  }

  /**
   * Sends [text] with [images] (docs/DECISIONS.md D-018): each photo is queued on the live session
   * (`image.attach_bytes`), then the prompt takes everything queued. A photo alone goes with
   * [photoOnlyText], since a prompt needs words. A [reply] goes in front of the words as Hermes' reply pointer (D-019).
   *
   * A message can go out while the bot is still working, as in Telegram (D-024): Hermes redirects the
   * running turn or runs the message after it (its `busy_input_mode`). An older Hermes answers
   * "session busy" instead; then the message waits here and goes out when the turn ends.
   */
  fun send(
    text: String, images: List<PreparedImage> = emptyList(), photoOnlyText: String = "", reply: ReplyQuote? = null,
    files: List<PreparedFile> = emptyList(),
  ) {
    val sid = liveSid ?: return
    val bare = images.isEmpty() && files.isEmpty()
    if (bare && reply == null && SlashCommands.name(text) != null) return command(text.trim())
    val trimmed = text.trim().ifEmpty { if (bare) return else if (images.isNotEmpty()) photoOnlyText.ifEmpty { "(photo)" } else files.joinToString(", ") { it.name } }
    val prompt = reply?.let { ReplyFormat.compose(it, trimmed) } ?: trimmed
    val duringTurn = _state.value.busy
    val key = "u-${System.nanoTime()}"
    _state.update {
      it.copy(
        messages = it.messages + ChatMessage(key, Role.USER, trimmed, images = images.map(PreparedImage::thumb), reply = reply, files = files.map(PreparedFile::name)),
        busy = true, error = null,
      )
    }
    viewModelScope.launch {
      runCatching {
        images.forEach { img ->
          socket?.call("image.attach_bytes", JSONObject().put("session_id", sid).put("filename", "photo.jpg").put("ext", ".jpg").put("content_base64", base64(img.jpeg)), ATTACH_TIMEOUT_MS)
        }
        // A file is stored in the session's workspace; the prompt names it with the reference Hermes hands back.
        val refs = files.map { f ->
          val res = socket?.call("file.attach", JSONObject().put("session_id", sid).put("name", f.name).put("data_url", "data:${f.mime};base64," + base64(f.bytes)), ATTACH_TIMEOUT_MS)
          res?.optString("ref_text").orEmpty().ifEmpty { throw RpcException("The server did not store ${f.name}", 0) }
        }
        submit(sid, FilePrep.withRefs(prompt, refs), key)
        // A turn that ended while this was on its way has nothing left to end the wait.
        if (!_state.value.busy) drainHeld()
      }.onFailure { e ->
        // During a turn the bot is still working whatever became of this message: its own events end `busy`.
        _state.update { it.copy(busy = if (duringTurn) it.busy else false, error = e.message) }
      }
    }
  }

  /** [key]: the user message this prompt is shown as, to mark it while it waits; null for one not on screen. */
  private suspend fun submit(sid: String, prompt: String, key: String? = null) {
    // Counted as running before it goes, so leaving right after sending does not close the session under it (D-031).
    val turn = LiveSessions.turn(sid)
    val wasRunning = turn.value
    turn.value = true
    val status = try {
      socket?.call("prompt.submit", JSONObject().put("session_id", sid).put("text", prompt))?.optString("status").orEmpty()
    } catch (e: Exception) {
      if (e !is RpcException || !busyRefusal(e)) {
        if (!wasRunning) turn.value = false
        throw e
      }
      // Refused as busy: a turn does run, and this message waits here for it to end.
      held.addLast((key ?: "") to prompt)
      mark(key) { it.copy(queued = true, held = true) }
      return
    }
    when (status) {
      // Runs after the turn in progress.
      "queued" -> mark(key) { it.copy(queued = true) }
      // The turn in progress took it in: what it writes from here on answers this message, so it goes below it.
      "redirected" -> _state.update { st ->
        redirected = true
        st.copy(messages = st.messages.mapNotNull { m ->
          if (m.role != Role.ASSISTANT || !m.streaming) m
          else if (m.text.isBlank() && m.tools.isEmpty()) null
          else m.copy(streaming = false, tools = m.tools.map { it.copy(done = true) })
        })
      }
    }
  }

  private fun mark(key: String?, change: (ChatMessage) -> ChatMessage) {
    if (key == null) return
    _state.update { st -> st.copy(messages = st.messages.map { if (it.key == key) change(it) else it }) }
  }

  /** Takes back a message that still waits on this phone ([ChatMessage.held]); one the server holds cannot be. */
  fun cancelQueued(key: String) {
    if (!held.removeAll { it.first == key }) return
    _state.update { st -> st.copy(messages = st.messages.filterNot { it.key == key }) }
  }

  /**
   * A slash command, as typed (D-025). `slash.exec` answers most with text; a skill or a command that
   * needs the live agent is refused there with 4018 and goes through `command.dispatch` instead
   * (tui_gateway/methods_tools.py). Either may hand back a prompt to send (`type: send`).
   */
  private fun command(text: String) {
    val sid = liveSid ?: return
    _state.update { it.copy(messages = it.messages + ChatMessage("u-${System.nanoTime()}", Role.USER, text), error = null) }
    viewModelScope.launch {
      runCatching {
        val res = try {
          socket?.call("slash.exec", JSONObject().put("session_id", sid).put("command", text), COMMAND_TIMEOUT_MS)
        } catch (e: RpcException) {
          if (e.code != RPC_USE_DISPATCH) throw e
          socket?.call(
            "command.dispatch",
            JSONObject().put("session_id", sid).put("name", SlashCommands.name(text)).put("arg", SlashCommands.argument(text)), COMMAND_TIMEOUT_MS,
          )
        } ?: return@runCatching
        val prompt = res.optString("message").takeIf { it.isNotBlank() && res.optString("type") in PROMPT_RESULTS }
        if (prompt != null) {
          res.optString("notice").takeIf { it.isNotBlank() }?.let { n ->
            _state.update { it.copy(messages = it.messages + ChatMessage("c-${System.nanoTime()}", Role.ASSISTANT, n.trim(), commandOutput = true)) }
          }
          _state.update { it.copy(busy = true) }
          submit(sid, prompt)
          return@runCatching
        }
        // /undo hands the message it took back for the user to edit and send again.
        if (res.optString("type") == "prefill") _state.update { it.copy(prefill = res.optString("message").ifBlank { null }) }
        val out = listOf(res.optString("notice"), res.optString("output"), res.optString("warning")).filter { it.isNotBlank() }.joinToString("\n\n")
        if (out.isNotBlank()) {
          _state.update { it.copy(messages = it.messages + ChatMessage("c-${System.nanoTime()}", Role.ASSISTANT, out.trim(), commandOutput = true)) }
        }
      }.onFailure { e -> _state.update { it.copy(error = e.message) } }
    }
  }

  /**
   * The model sheet was opened: the profile's model list (`/api/model/options`) and this chat's
   * thinking effort (`config.get reasoning`) are read. Either may be missing on an older Hermes.
   */
  fun loadModelChoices() {
    val sid = liveSid
    val api = connection.api
    _state.update { it.copy(picker = it.picker.copy(loading = true, error = null)) }
    viewModelScope.launch {
      val options = runCatching { withContext(Dispatchers.IO) { api?.modelOptions(_state.value.profile ?: profile) } }
      val effort = if (sid == null) null else runCatching {
        socket?.call("config.get", JSONObject().put("key", "reasoning").put("session_id", sid))?.optString("value")
      }.getOrNull()?.ifEmpty { null }
      _state.update {
        it.copy(picker = it.picker.copy(
          loading = false, options = options.getOrNull() ?: it.picker.options, unavailable = api != null && options.isSuccess && options.getOrNull() == null,
          error = options.exceptionOrNull()?.message, effort = effort ?: it.picker.effort,
        ))
      }
    }
  }

  /**
   * Switches this chat to [model] of [provider] (`config.set model`, session-scoped: the profile's
   * default stays). Hermes may ask to confirm an expensive model first; [confirmed] answers that.
   */
  fun setModel(provider: String, model: String, confirmed: Boolean = false) {
    val sid = liveSid ?: return
    _state.update { it.copy(picker = it.picker.copy(busy = true, error = null, confirm = null)) }
    viewModelScope.launch {
      runCatching {
        socket?.call(
          "config.set",
          JSONObject().put("session_id", sid).put("key", "model").put("value", ModelPick.value(model, provider)).put("confirm_expensive_model", confirmed),
          COMMAND_TIMEOUT_MS,
        )
      }.onSuccess { res ->
        _state.update { st ->
          when (val a = res?.let { ModelPick.answer(it, provider, model) }) {
            null -> st.copy(picker = st.picker.copy(busy = false))
            is ModelPick.Answer.Confirm -> st.copy(picker = st.picker.copy(busy = false, confirm = a.ask))
            // Hermes' own note on the switch (a model it could not check, a switch that waits for the turn to end).
            is ModelPick.Answer.Switched -> st.copy(
              model = a.model, picker = st.picker.copy(busy = false),
              messages = if (a.note.isEmpty()) st.messages else st.messages + ChatMessage("c-${System.nanoTime()}", Role.ASSISTANT, a.note, commandOutput = true),
            )
          }
        }
      }.onFailure { e -> _state.update { it.copy(picker = it.picker.copy(busy = false, error = e.message ?: e.javaClass.simpleName)) } }
    }
  }

  fun dismissModelConfirm() = _state.update { it.copy(picker = it.picker.copy(confirm = null)) }

  /** Sets this chat's thinking effort (`config.set reasoning`, session-scoped). */
  fun setEffort(effort: String) {
    val sid = liveSid ?: return
    _state.update { it.copy(picker = it.picker.copy(busy = true, error = null)) }
    viewModelScope.launch {
      runCatching { socket?.call("config.set", JSONObject().put("session_id", sid).put("key", "reasoning").put("value", effort)) }
        .onSuccess { res -> _state.update { it.copy(picker = it.picker.copy(busy = false, effort = ModelPick.effortSet(res, effort))) } }
        .onFailure { e -> _state.update { it.copy(picker = it.picker.copy(busy = false, error = e.message ?: e.javaClass.simpleName)) } }
    }
  }

  /** The turn ended: the next message that waited for it goes out (it starts a turn of its own). */
  private fun drainHeld() {
    val sid = liveSid ?: return
    val (key, next) = held.removeFirstOrNull() ?: return
    mark(key.ifEmpty { null }) { it.copy(queued = false, held = false) }
    _state.update { it.copy(busy = true) }
    viewModelScope.launch {
      runCatching { submit(sid, next, key.ifEmpty { null }) }.onFailure { e -> _state.update { it.copy(busy = false, error = e.message) } }
    }
  }

  /** A recording turned into text by the server (`/api/audio/transcribe`); the words, or why not. */
  suspend fun transcribe(audio: ByteArray): Result<String> = runCatching {
    val api = connection.api ?: throw IllegalStateException("Not connected")
    withContext(Dispatchers.IO) { api.transcribe(audio, VoiceRecorder.MIME, _state.value.profile ?: profile) }
  }

  fun stop() {
    val sid = liveSid ?: return
    viewModelScope.launch { runCatching { socket?.call("session.interrupt", JSONObject().put("session_id", sid)) } }
  }

  /** Answers [requestId], the request the user was looking at, and no other: one that is over by now takes no answer. */
  fun answerApproval(requestId: String, choice: String) {
    if (!ApprovalLine.has(_state.value, requestId)) return
    socket?.respond(requestId, JSONObject().put("choice", choice))
    alerts?.clear(requestId)
    _state.update { ApprovalLine.without(it, requestId) }
  }

  /** [answers]: qid → the chosen text (single) or list of texts (multi-select); a missing qid is skipped. */
  fun answerClarify(answers: Map<String, Any>) {
    val req = _state.value.clarify ?: return
    socket?.respond(req.requestId, clarifyResult(req, answers))
    alerts?.clear(req.requestId)
    _state.update { it.copy(clarify = null) }
  }

  /** Skips every question; the agent is told the user did not answer. */
  fun skipClarify() {
    val req = _state.value.clarify ?: return
    socket?.respond(req.requestId, JSONObject())
    alerts?.clear(req.requestId)
    _state.update { it.copy(clarify = null) }
  }

  fun prefillTaken() = _state.update { it.copy(prefill = null) }

  fun dismissError() = _state.update { it.copy(error = null, errorCode = null) }

  private fun onServerRequest(req: ServerRequest) {
    val reqSid = req.params.optString("session_id")
    if (reqSid.isNotEmpty() && reqSid != liveSid) return
    when (req.method) {
      "approval" -> {
        val choices = req.params.optJSONArray("choices")?.let { a -> (0 until a.length()).map { a.getString(it) } }
          ?: listOf("once", "deny")
        val approval = ApprovalRequest(
          requestId = req.id, sessionId = reqSid,
          command = req.params.optString("command"),
          description = req.params.optString("description").ifEmpty { req.params.optString("label") },
          choices = choices,
        )
        _state.update { ApprovalLine.joined(it, approval) }
        if (!foreground.value) alerts?.approval(approval, _state.value.title)
      }
      "clarify" -> {
        val clarify = parseClarify(req)
        if (clarify == null) {
          socket?.respond(req.id, JSONObject())
          return
        }
        _state.update { it.copy(clarify = clarify) }
        if (!foreground.value) alerts?.clarify(clarify, _state.value.title)
      }
      else -> socket?.decline(req.id)
    }
  }

  internal fun onEvent(ev: RpcEvent) {
    val p = ev.payload
    when (ev.type) {
      "message.start" -> _state.update { st ->
        redirected = false
        // The turn that starts is the one the oldest waiting message asked for.
        val waiting = st.messages.firstOrNull { it.queued && !it.held }?.key
        st.copy(busy = true, messages = st.messages.map { if (it.key == waiting) it.copy(queued = false) else it } + ChatMessage("a-" + p.optString("turn_id", System.nanoTime().toString()), Role.ASSISTANT, "", streaming = true))
      }
      "message.delta" -> appendToStreaming(p.optString("text"))
      "thinking.delta", "reasoning.delta" -> _state.update { it.copy(thinking = p.optString("text").isNotEmpty()) }
      "tool.start" -> updateStreaming { m ->
        m.copy(tools = m.tools + ToolCall(p.optString("tool_id"), p.optString("name"), p.optString("preview").ifEmpty { p.optString("context") }, done = false))
      }
      "tool.complete" -> updateStreaming { m ->
        m.copy(tools = m.tools.map { t -> if (t.id == p.optString("tool_id")) t.copy(done = true, summary = p.optString("summary").ifEmpty { t.summary }) else t })
      }
      "message.complete" -> {
        val finalText = p.optString("text")
        val failed = p.optString("status") == "error"
        _state.update { st ->
          val msgs = st.messages.toMutableList()
          val idx = msgs.indexOfLast { it.role == Role.ASSISTANT && it.streaming }
          if (idx >= 0) {
            // After a redirect the final copy holds the whole turn, part of which already stands above the
            // message that redirected it: the part streamed since is kept as it is.
            val whole = if (redirected) msgs[idx].text.ifEmpty { finalText } else finalText.ifEmpty { msgs[idx].text }
            msgs[idx] = msgs[idx].copy(text = whole, streaming = false)
          } else if (finalText.isNotEmpty() && !redirected) {
            msgs += ChatMessage("a-${System.nanoTime()}", Role.ASSISTANT, finalText)
          }
          st.copy(messages = msgs, busy = false, thinking = false, status = null, error = if (failed) finalText else st.error)
        }
        redirected = false
        drainHeld()
        if (!foreground.value) {
          val reply = _state.value.messages.lastOrNull { it.role == Role.ASSISTANT }?.text.orEmpty()
          // A failed turn's text is the error itself; a finished one may have streamed without a final copy.
          val text = if (failed) finalText.ifEmpty { reply } else reply.ifEmpty { finalText }
          alerts?.replied(storedSessionId, _state.value.profile, _state.value.title, text, failed)
        }
      }
      "session.title" -> _state.update { it.copy(title = p.optString("title")) }
      "session.info" -> _state.update { it.copy(model = p.optString("model").ifEmpty { it.model }) }
      "status.update" -> _state.update { it.copy(status = p.optString("text").ifEmpty { null }) }
      "request.cancel" -> {
        val id = p.optString("id")
        alerts?.clear(id)
        _state.update { st ->
          ApprovalLine.without(st, id).copy(clarify = st.clarify?.takeUnless { it.requestId == id })
        }
      }
      "error" -> {
        _state.update { it.copy(error = p.optString("message").ifEmpty { p.toString() }, busy = false) }
        drainHeld()
      }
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
    pendingRequestIds().forEach { alerts?.clear(it) }
    val sid = liveSid
    val s = socket
    sid?.let(LiveSessions::release)
    val following = tracker
    tracker = null
    if (sid != null && s != null) {
      // Frees the live gateway session; the transcript stays stored on the server. A turn still running
      // is let finish first: closing now would throw its answer away (D-031).
      val stored = storedSessionId
      kotlinx.coroutines.GlobalScope.launch {
        withContext(NonCancellable) {
          try {
            LiveSessions.closeAfterTurn(sid, stored, s.state, CLOSE_WAIT_MS) {
              runCatching { s.call("session.close", JSONObject().put("session_id", sid), 5_000) }
            }
          } finally {
            following?.cancel()
          }
        }
      }
    } else {
      following?.cancel()
    }
  }

  /**
   * The live session this chat now writes on [s]; the one it held before (a reconnect may get a new
   * one) is let go. Its turns are followed on [s] beyond this view model, for the close on leaving.
   */
  @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
  private fun holdLive(sid: String, s: HermesSocket) {
    // A chat left while its resume was on the way holds nothing: onCleared has already run.
    if (closedByUser) return
    val next = sid.ifEmpty { null }
    if (next != liveSid) {
      liveSid?.let(LiveSessions::release)
      liveSid = next
      next?.let(LiveSessions::hold)
    }
    tracker?.cancel()
    tracker = next?.let { LiveSessions.track(it, s.events, kotlinx.coroutines.GlobalScope) }
  }

  companion object {
    /** An outage the user saw this long is told in the chat even when no reply was cut off. */
    const val MIN_GAP_MS = 10_000L

    /**
     * How long a left chat waits for its running turn before leaving the session to the gateway's own
     * reapers (which spare a running turn) instead of closing it.
     */
    const val CLOSE_WAIT_MS = 2 * 60 * 60 * 1000L

    /** The line an outage leaves in the chat, or null when it is not worth one (see [linkBack]). */
    fun linkGap(downMs: Long, upMs: Long, busy: Boolean, seen: Boolean): LinkGap? =
      if (busy || (seen && upMs - downMs >= MIN_GAP_MS)) LinkGap(downMs, upMs, busy) else null
    /** Hermes refused to resume a kanban worker's transcript (`session.resume` error 4132). */
    const val KANBAN_OWNED = "kanban_owned"
    /** Hermes refused to resume the session for another lasting reason (error 4130: too long to resume). */
    const val RESUME_REFUSED = "resume_refused"
    /** `tui_gateway/methods_session.py` `_resume_guard`: refusals that a retry cannot change. */
    private const val RPC_KANBAN_OWNED = 4132
    /** `prompt.submit` on a Hermes that takes no message while a turn runs. */
    private const val RPC_SESSION_BUSY = 4009
    /** `slash.exec`: this command runs through `command.dispatch`. */
    private const val RPC_USE_DISPATCH = 4018
    /** A slash worker starts on first use and a command may call a model (/compress). */
    private const val COMMAND_TIMEOUT_MS = 120_000L
    /** `command.dispatch` results that carry a prompt to send as the user's next message. */
    private val PROMPT_RESULTS = setOf("send", "skill")

    fun busyRefusal(e: Throwable): Boolean = e is RpcException && e.code == RPC_SESSION_BUSY
    private const val RPC_RESUME_TOO_LARGE = 4130

    /** The [ChatUiState.errorCode] for a failure that retrying cannot fix; null = reconnect as usual. */
    internal fun finalCode(e: Throwable): String? = when {
      e is UpgradeRefused && e.isFinal -> if (e.isAuth) "ws_auth" else "ws_blocked"
      e is RpcException && e.code == RPC_KANBAN_OWNED -> KANBAN_OWNED
      e is RpcException && e.code == RPC_RESUME_TOO_LARGE -> RESUME_REFUSED
      else -> null
    }

    /** Hermes takes up to 25 MB per photo; reading and writing one over a slow link needs more than a chat message's wait. */
    private const val ATTACH_TIMEOUT_MS = 60_000L

    private fun base64(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)

    internal fun historyMessage(o: JSONObject): ChatMessage? {
      val role = when (o.optString("role")) { "user" -> Role.USER; "assistant" -> Role.ASSISTANT; else -> return null }
      val text = com.jeiel85.caduceus.data.net.userVisible(o.optString("text").ifEmpty { o.optString("content") }, role == Role.USER)
      if (text.isBlank()) return null
      val (reply, said) = if (role == Role.USER) ReplyFormat.parse(text) else null to text
      // Files sent with it come back as the references the prompt ended with: shown as the chips they were sent as.
      val (words, files) = if (role == Role.USER) FilePrep.splitRefs(said) else said to emptyList()
      return ChatMessage("h-" + o.optString("row_id", System.nanoTime().toString()), role, words, reply = reply, files = files)
    }

    /**
     * The answer a resumed transcript ends with: its last row with text, when the bot wrote it. Null
     * when the user's message is the last one (the turn left no answer).
     */
    internal fun lastAnswer(history: JSONArray): String? =
      (0 until history.length()).mapNotNull { i -> history.optJSONObject(i)?.let(::historyMessage) }
        .lastOrNull()?.takeIf { it.role == Role.ASSISTANT }?.text

    /**
     * [msgs] after a reconnect that found no turn running: a reply still marked as streaming is over.
     * It takes [answer] (the stored final text) when there is one, keeps what had streamed otherwise,
     * and is dropped when nothing of it is left to show.
     */
    internal fun settleStreaming(msgs: List<ChatMessage>, answer: String?): List<ChatMessage> {
      val last = msgs.indexOfLast { it.role == Role.ASSISTANT && it.streaming }
      if (last < 0) return msgs
      return msgs.mapIndexedNotNull { i, m ->
        if (m.role != Role.ASSISTANT || !m.streaming) return@mapIndexedNotNull m
        val text = if (i == last && !answer.isNullOrBlank()) answer else m.text
        if (text.isBlank() && m.tools.isEmpty()) null else m.copy(text = text, streaming = false, tools = m.tools.map { it.copy(done = true) })
      }
    }

    /** [msgs] without their first user message (a cron run's prompt). */
    internal fun withoutPrompt(msgs: List<ChatMessage>): List<ChatMessage> {
      val i = msgs.indexOfFirst { it.role == Role.USER }
      // A run that ended silently stored no prompt: its first user message is the user's own.
      return if (i < 0 || !com.jeiel85.caduceus.watch.CronWatch.isCronPrompt(msgs[i].text)) msgs else msgs.filterIndexed { j, _ -> j != i }
    }

    /**
     * A continued cron session's [msgs] (prompt already left out) with the run's own answer marked as a report:
     * the bot's messages before anything the user wrote. Later answers are ordinary conversation.
     */
    internal fun cronReport(msgs: List<ChatMessage>): List<ChatMessage> {
      val firstUser = msgs.indexOfFirst { it.role == Role.USER }.let { if (it < 0) msgs.size else it }
      return msgs.mapIndexed { i, m -> if (i < firstUser && m.role == Role.ASSISTANT) m.copy(cronReport = true) else m }
    }

    /** 1 s, 2 s, 4 s … capped at 30 s, ±20 % so several clients do not retry in lockstep. */
    internal fun backoffMs(attempt: Int, jitter: Double = Random.nextDouble()): Long {
      val base = min(30_000.0, 1_000.0 * 2.0.pow(attempt.coerceIn(0, 5)))
      return (base * (0.8 + 0.4 * jitter)).toLong()
    }

    /** Same validation as Hermes Desktop (store/clarify.ts): blank questions dropped, multi-select only with choices. */
    internal fun parseClarify(req: ServerRequest): ClarifyRequest? {
      val qs = req.params.optJSONArray("questions").objectsOrEmpty().mapNotNull { q ->
        val qid = q.optString("qid").trim()
        val text = q.optString("question").trim()
        if (qid.isEmpty() || text.isEmpty()) return@mapNotNull null
        val choices = q.optJSONArray("choices")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).trim().ifEmpty { null } } }.orEmpty()
        ClarifyQuestion(qid, text, choices, multiSelect = q.optBoolean("multi_select") && choices.isNotEmpty())
      }
      if (qs.isEmpty()) return null
      return ClarifyRequest(req.id, req.params.optString("session_id"), qs)
    }

    internal fun clarifyResult(req: ClarifyRequest, answers: Map<String, Any>): JSONObject {
      val out = JSONObject()
      req.questions.forEach { q ->
        when (val a = answers[q.qid]) {
          is List<*> -> out.put(q.qid, JSONArray(a.map { it.toString() }))
          is String -> if (a.isNotBlank()) out.put(q.qid, a.trim()) else out.put(q.qid, JSONObject.NULL)
          else -> out.put(q.qid, JSONObject.NULL)
        }
      }
      return JSONObject().put("answers", out).put("outcome", "submitted")
    }

    private fun JSONArray?.objectsOrEmpty(): List<JSONObject> =
      if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
  }
}
