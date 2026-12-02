package com.jeiel85.caduceus.ui.kanban

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.KanbanBoard
import com.jeiel85.caduceus.data.model.KanbanDetail
import com.jeiel85.caduceus.data.model.KanbanTask
import com.jeiel85.caduceus.data.model.KanbanWorkflow
import com.jeiel85.caduceus.data.net.ApiException
import com.jeiel85.caduceus.data.net.KanbanApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class KanbanState(
  val board: KanbanBoard? = null,
  val loading: Boolean = false,
  val error: String? = null,
  /** The server has no kanban plugin (404 on its routes). */
  val unavailable: Boolean = false,
)

data class TaskDetailState(
  val id: String,
  val detail: KanbanDetail? = null,
  val loading: Boolean = true,
  val error: String? = null,
  /** An action on this card is in flight; its buttons wait. */
  val busy: Boolean = false,
)

/**
 * The Tasks tab and a card's detail on the active server (Hermes kanban plugin, D-020). The board
 * reloads when the link comes online and, while a screen [watch]es, whenever the plugin's
 * `/events` socket reports a change; without the socket it is polled.
 */
class KanbanViewModel(app: Application) : AndroidViewModel(app) {
  private val c = app.container
  private val _state = MutableStateFlow(KanbanState())
  val state: StateFlow<KanbanState> = _state.asStateFlow()
  private val _detail = MutableStateFlow<TaskDetailState?>(null)
  val detail: StateFlow<TaskDetailState?> = _detail.asStateFlow()
  private val _toast = MutableStateFlow<String?>(null)
  val toast: StateFlow<String?> = _toast.asStateFlow()
  var workflow: KanbanWorkflow = KanbanWorkflow.DEFAULT
    private set

  /** Cards waiting on the user, for the tab badge and the Home card. */
  val needsYou: StateFlow<Int> = state.map { s -> s.board?.tasks?.let(KanbanRules::needsYou) ?: 0 }
    .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

  private val changed = Channel<Unit>(Channel.CONFLATED)
  /**
   * Bumped when the active server changes. A load captures it before its request and drops its
   * response if it changed meanwhile, so a slow reply from the old server cannot overwrite the new one.
   */
  @Volatile private var generation = 0
  private var watchers = 0
  private var watchJob: Job? = null
  private var server: String? = null

  init {
    viewModelScope.launch {
      c.connection.state.collect { st ->
        if (st is LinkState.Online) {
          if (st.server.id != server) {
            server = st.server.id; generation++; workflow = KanbanWorkflow.DEFAULT; _state.value = KanbanState()
            // A card opened from another server's alert is waiting for this switch: keep it and load it here.
            _detail.update { it?.let { d -> TaskDetailState(d.id) } }
          }
          refresh()
          _detail.value?.let { d -> launch { loadDetail(d.id) } }
          val gen = generation
          runCatching { withApi { it.workflow() } }.onSuccess { if (gen == generation) workflow = it }
          if (watchers > 0) restartWatch()
        }
      }
    }
    // Socket frames and actions ask for a reload; bursts collapse into one.
    viewModelScope.launch {
      changed.receiveAsFlow().collect {
        delay(400)
        reloadQuietly()
      }
    }
  }

  private suspend fun <T> withApi(block: (KanbanApi) -> T): T {
    val api = c.connection.api ?: throw IllegalStateException("offline")
    return withContext(Dispatchers.IO) { block(KanbanApi(api)) }
  }

  fun refresh() = viewModelScope.launch {
    _state.update { it.copy(loading = true, error = null) }
    load()
  }

  private suspend fun load() {
    val gen = generation
    runCatching { withApi { it.board() } }
      .onSuccess { b ->
        if (gen != generation) return@onSuccess
        _state.update { it.copy(board = b, loading = false, error = null, unavailable = false) }
        // The board loads again after the watch stopped on a missing plugin (whatever failed in between):
        // live updates resume for a visible tab. A running watch (this load may be its own) is left alone.
        if (watchers > 0 && watchJob?.isActive != true) restartWatch()
      }
      .onFailure { e ->
        if (gen != generation) return@onFailure
        val missing = e is ApiException && e.code == 404
        _state.update { it.copy(loading = false, error = if (missing) null else e.message, unavailable = missing) }
      }
  }

  private suspend fun reloadQuietly() {
    load()
    _detail.value?.let { d -> loadDetail(d.id) }
  }

  // ── live updates ─────────────────────────────────────────────────────────────

  /** A screen showing kanban data is visible; pair every call with [unwatch]. */
  fun watch() {
    watchers++
    if (watchers == 1) restartWatch()
  }

  fun unwatch() {
    watchers = (watchers - 1).coerceAtLeast(0)
    if (watchers == 0) { watchJob?.cancel(); watchJob = null }
  }

  private fun restartWatch() {
    watchJob?.cancel()
    watchJob = viewModelScope.launch {
      var backoff = 2_000L
      while (true) {
        val closed = kotlinx.coroutines.CompletableDeferred<Unit>()
        val socket: WebSocket? = runCatching {
          val since = _state.value.board?.latestEventId
          c.connection.openWebSocket(
            KanbanApi.BASE + "/events", if (since != null && since > 0) mapOf("since" to since.toString()) else emptyMap(),
            object : WebSocketListener() {
              override fun onOpen(webSocket: WebSocket, response: Response) { backoff = 2_000L }
              override fun onMessage(webSocket: WebSocket, text: String) { changed.trySend(Unit) }
              override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete(Unit) }
              override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.complete(Unit) }
            },
          )
        }.getOrNull()
        try {
          if (socket == null) {
            // No socket (old server, proxy that blocks it): poll while someone watches.
            delay(POLL_MS); reloadQuietly()
            if (_state.value.unavailable) break
            continue
          }
          closed.await()
        } finally {
          socket?.cancel()
        }
        delay(backoff)
        backoff = (backoff * 2).coerceAtMost(30_000L)
        reloadQuietly()
        // No kanban plugin on this server (404): reopening `/events` every 30 s would only fail again.
        // A refresh that finds the plugin starts watching again (see [load]).
        if (_state.value.unavailable) break
      }
    }
  }

  // ── detail ───────────────────────────────────────────────────────────────────

  fun open(id: String) {
    if (_detail.value?.id != id) _detail.value = TaskDetailState(id)
    viewModelScope.launch { loadDetail(id) }
  }

  fun close() { _detail.value = null }

  private suspend fun loadDetail(id: String) {
    val gen = generation
    runCatching { withApi { it.task(id) } }
      .onSuccess { d -> if (gen == generation) _detail.update { cur -> if (cur?.id == id) cur.copy(detail = d, loading = false, error = null) else cur } }
      .onFailure { e -> if (gen == generation) _detail.update { cur -> if (cur?.id == id) cur.copy(loading = false, error = e.message) else cur } }
  }

  // ── actions ──────────────────────────────────────────────────────────────────

  /** Runs [block] on a card, then reloads; a refusal (409 with the server's reason) becomes the toast. */
  private fun act(id: String?, done: String?, onDone: () -> Unit = {}, block: (KanbanApi) -> Unit) = viewModelScope.launch {
    id?.let { i -> _detail.update { if (it?.id == i) it.copy(busy = true) else it } }
    val gen = generation
    runCatching { withApi(block) }
      // The outcome of an action on a server that was left meanwhile is not told on the next one.
      .onSuccess { if (gen == generation) done?.let { _toast.value = it }; onDone() }
      .onFailure { e -> if (gen == generation) _toast.value = e.message ?: e.javaClass.simpleName }
    id?.let { i -> _detail.update { if (it?.id == i) it.copy(busy = false) else it } }
    reloadQuietly()
  }

  fun create(title: String, body: String?, assignee: String?, start: Boolean, done: String, onDone: () -> Unit) =
    act(null, done, onDone) { it.create(title, body, assignee, start) }

  fun comment(id: String, text: String, onDone: () -> Unit) = act(id, null, onDone) { it.comment(id, text) }
  fun answer(id: String, text: String, done: String, onDone: () -> Unit) = act(id, done, onDone) { it.answer(id, text) }
  fun start(id: String, done: String) = act(id, done) { it.start(id) }
  fun hold(id: String, done: String) = act(id, done) { it.hold(id) }
  fun complete(task: KanbanTask, note: String, done: String) = act(task.id, done, onDone = { markToldDone(task, note) }) { it.complete(task, note) }

  /**
   * The user finished a bot's card here: the 15-minute check and the ntfy hook would otherwise announce
   * it as done by the bot. Marks the alert they would raise (same key, [KanbanWatch.alertKey]) as told.
   */
  private fun markToldDone(task: KanbanTask, note: String) {
    val serverId = server ?: return
    val after = task.copy(status = com.jeiel85.caduceus.data.model.KanbanStatus.DONE, latestSummary = note.trim())
    val kind = com.jeiel85.caduceus.watch.KanbanWatch.kindOf(after) ?: return
    c.recentAlerts.claim(com.jeiel85.caduceus.watch.KanbanWatch.alertKey(serverId, com.jeiel85.caduceus.watch.KanbanWatch.Alert(after, kind)))
  }
  fun assign(task: KanbanTask, profile: String?, done: String) = act(task.id, done) { it.assign(task, profile) }
  fun archive(id: String, done: String, onDone: () -> Unit) = act(id, done, onDone) { it.archive(id) }
  fun delete(id: String, done: String, onDone: () -> Unit) = act(id, done, onDone) { it.delete(id) }

  fun consumeToast() { _toast.value = null }

  private companion object { const val POLL_MS = 20_000L }
}
