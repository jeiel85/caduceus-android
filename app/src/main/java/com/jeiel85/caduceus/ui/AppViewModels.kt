package com.jeiel85.caduceus.ui

import android.app.Application
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.Profile
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.ServerStatus
import com.jeiel85.caduceus.data.model.SessionSummary
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Draft of the connect form. Secrets are only held here until saved. */
data class ServerDraft(
  val config: ServerConfig,
  val password: String = "",
  val sshPassword: String = "",
  val sshKey: String = "",
  val sshPassphrase: String = "",
  /** Proxy headers to save; null keeps the saved ones, an empty map removes them. */
  val headers: Map<String, String>? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
  private val c = app.container
  val servers: StateFlow<List<ServerConfig>> = c.store.servers
  val link: StateFlow<LinkState> = c.connection.state

  private val _theme = MutableStateFlow(runCatching { ThemeMode.valueOf(c.settings.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM))
  val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

  val activeId: String? get() = c.store.activeServerId

  /**
   * Checks a saved server step by step: connects to it anew, then times one API call and opens the
   * gateway socket chats use. When the check is over the server that was in use comes back.
   * Declared above `init`, whose first connect already tells it of the server picked.
   */
  private val checker = com.jeiel85.caduceus.data.ConnectionChecker(
    viewModelScope,
    active = { c.store.activeServerId },
    probe = { server ->
      c.store.activeServerId = server.id
      c.connection.connect(server)
      val link = c.connection.state.value
      val api = c.connection.api
      var ms: Long? = null
      var gateway: String? = null
      if (link is LinkState.Online && api != null) {
        ms = runCatching { withContext(Dispatchers.IO) { val t = System.nanoTime(); api.status(); (System.nanoTime() - t) / 1_000_000 } }.getOrNull()
        gateway = runCatching { c.connection.socket() }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
      }
      com.jeiel85.caduceus.data.CheckProbe(link, ms, gateway)
    },
    // Removed meanwhile: the checked server stays the one in use.
    goBack = { id -> c.store.get(id)?.let { c.store.activeServerId = id; c.connection.connect(it) } },
  )

  init {
    c.store.activeServerId?.let { id -> c.store.get(id)?.let { connect(it) } }
    // Online to a server: ntfy delivery is turned on the first time, or brought in step (D-017).
    viewModelScope.launch {
      link.collect { st ->
        val api = c.connection.api
        if (st is LinkState.Online && api != null) {
          try {
            c.ntfySync.connected(app, st.server, api)
          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            android.util.Log.w("MainViewModel", "ntfy setup skipped: ${e.javaClass.simpleName}")
          }
        }
      }
    }
  }

  fun setTheme(mode: ThemeMode) {
    _theme.value = mode
    c.settings.edit().putString("theme", mode.name).apply()
  }

  fun connect(server: ServerConfig, password: String? = null) {
    checker.stay()
    c.store.activeServerId = server.id
    viewModelScope.launch { c.connection.connect(server, password) }
  }

  fun reconnect() { c.store.activeServerId?.let { id -> c.store.get(id)?.let { connect(it) } } }

  /** The connection check started from the settings, while its dialog is open. */
  val check: StateFlow<com.jeiel85.caduceus.data.CheckResult?> = checker.check

  fun checkConnection(server: ServerConfig) = checker.start(server)

  fun dismissCheck() = checker.dismiss()

  /** Saves the draft and connects with it; returns immediately (watch [link]). */
  fun saveAndConnect(d: ServerDraft) {
    val s = c.store
    s.upsert(d.config)
    if (d.sshPassword.isNotEmpty()) s.putSecret(d.config.id, Secret.SSH_PASSWORD, d.sshPassword)
    if (d.sshKey.isNotEmpty()) s.putSecret(d.config.id, Secret.SSH_PRIVATE_KEY, d.sshKey)
    if (d.sshPassphrase.isNotEmpty()) s.putSecret(d.config.id, Secret.SSH_KEY_PASSPHRASE, d.sshPassphrase)
    d.headers?.let { s.putExtraHeaders(d.config.id, it) }
    // A changed address or user invalidates the old tokens.
    s.putTokens(d.config.id, null)
    connect(d.config, d.password.ifEmpty { null })
  }

  /** Names of the proxy headers saved for [id] (values stay hidden in the form). */
  fun savedHeaderNames(id: String): List<String> = c.store.extraHeaders(id).keys.toList()

  fun remove(id: String) {
    if (c.store.activeServerId == id) c.connection.disconnect()
    c.store.remove(id)
    c.botNames.forget(id)
    c.activityNotifier.forgetServer(id)
    c.alertHistory.forgetServer(id)
    // When each bot's conversation was last read (DashboardViewModel.seen), kept as "<server>/<profile>".
    val seen = getApplication<Application>().getSharedPreferences("bot_seen", android.content.Context.MODE_PRIVATE)
    seen.edit().apply { seen.all.keys.filter { it.startsWith("$id/") }.forEach(::remove) }.apply()
    c.store.activeServerId?.let { next -> c.store.get(next)?.let { connect(it) } }
  }

  /** A saved dashboard password or, for token sign-in, a saved session token. */
  fun hasSavedPassword(id: String) =
    c.store.secret(id, Secret.DASHBOARD_PASSWORD) != null || c.store.secret(id, Secret.SESSION_TOKEN) != null
}

data class Overview(
  val status: ServerStatus? = null,
  val profiles: List<Profile> = emptyList(),
  val cron: List<CronJob> = emptyList(),
  val loading: Boolean = false,
  val error: String? = null,
)

data class SessionsState(
  val items: List<SessionSummary> = emptyList(),
  /** Server-side count for the current filter; null for search results (one unpaged list). */
  val total: Int? = null,
  /** Server offset of the next page (rows returned so far, duplicates included). */
  val nextOffset: Int = 0,
  val loadingMore: Boolean = false,
  val profile: String? = null,
  val query: String = "",
  /** Showing the archive instead of the list. */
  val archived: Boolean = false,
  val loading: Boolean = false,
  val error: String? = null,
)

/**
 * The bot rows of the last recent-session list. Search results and the archive are not that list, so
 * the rows built before stay while one of them is shown and while the list is read again afterwards.
 * Rows of another server are never kept.
 */
class KeptBotRows {
  private var last: List<com.jeiel85.caduceus.ui.chat.BotRow> = emptyList()
  private var lastServer: String? = null

  fun rows(server: String, s: SessionsState, build: () -> List<com.jeiel85.caduceus.ui.chat.BotRow>): List<com.jeiel85.caduceus.ui.chat.BotRow> {
    if (server != lastServer) { lastServer = server; last = emptyList() }
    if (s.query.isNotBlank() || s.archived || (s.loading && s.items.isEmpty() && last.isNotEmpty())) return last
    return build().also { last = it }
  }
}

/** Pinned sessions first, each group in the order the server gave (a server that sorts them itself is left as it is). */
internal fun List<SessionSummary>.pinnedFirst(): List<SessionSummary> = sortedByDescending { it.pinned }

/** Home, Chats and Automations data for the active server. Reloads when the link comes online. */
class DashboardViewModel(app: Application) : AndroidViewModel(app) {
  private val c = app.container
  private val _overview = MutableStateFlow(Overview())
  val overview: StateFlow<Overview> = _overview.asStateFlow()
  private val _sessions = MutableStateFlow(SessionsState())
  val sessions: StateFlow<SessionsState> = _sessions.asStateFlow()
  private val _toast = MutableStateFlow<String?>(null)
  val toast: StateFlow<String?> = _toast.asStateFlow()
  private val seenPrefs = app.getSharedPreferences("bot_seen", android.content.Context.MODE_PRIVATE)
  private val _seenTick = MutableStateFlow(0)
  private val _avatars = MutableStateFlow<Map<String, androidx.compose.ui.graphics.ImageBitmap>>(emptyMap())
  /** Each bot's picture by profile name (`profiles.get_asset`); a bot without one is absent and shows its initial. */
  val avatars: StateFlow<Map<String, androidx.compose.ui.graphics.ImageBitmap>> = _avatars.asStateFlow()
  private var avatarServer: String? = null
  private val kept = KeptBotRows()
  /** The chat tab's bots (docs/DECISIONS.md D-016): one row per profile, from the recent sessions and host alerts. */
  val bots: StateFlow<List<com.jeiel85.caduceus.ui.chat.BotRow>> =
    kotlinx.coroutines.flow.combine(_overview, _sessions, c.alertHistory.entries, _seenTick) { o, s, alerts, _ ->
      val server = c.store.activeServerId.orEmpty()
      kept.rows(server, s) {
        com.jeiel85.caduceus.ui.chat.BotThread.rows(o.profiles, s.items, alerts.filter { it.serverId == server }) { p -> seen(server, p) }
      }
    }.kotlinx_stateIn()
  private var searchJob: Job? = null
  /** Bumped by every full reload, so a "load more" that started before it is dropped. */
  private var generation = 0

  init {
    viewModelScope.launch {
      c.connection.state.collect { if (it is LinkState.Online) { refreshOverview(); refreshSessions() } }
    }
  }

  private fun <T> kotlinx.coroutines.flow.Flow<List<T>>.kotlinx_stateIn(): StateFlow<List<T>> =
    stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

  /** When [profile]'s conversation was last opened (epoch s); a bot never opened counts from now, not from its first run. */
  private fun seen(server: String, profile: String): Double {
    val key = "$server/$profile"
    val ms = seenPrefs.getLong(key, 0L)
    if (ms != 0L) return ms / 1000.0
    val now = System.currentTimeMillis()
    seenPrefs.edit().putLong(key, now).apply()
    return now / 1000.0
  }

  /** The bot's conversation was opened or left: what it showed is read. */
  fun markBotSeen(profile: String) {
    val server = c.store.activeServerId ?: return
    seenPrefs.edit().putLong("$server/$profile", System.currentTimeMillis()).apply()
    _seenTick.update { it + 1 }
  }

  private suspend fun <T> withApi(block: (HermesApi) -> T): T {
    val api = c.connection.api ?: throw IllegalStateException("offline")
    return withContext(Dispatchers.IO) { block(api) }
  }

  fun refreshOverview() = viewModelScope.launch {
    _overview.update { it.copy(loading = true, error = null) }
    runCatching {
      val status = withApi { it.status() }
      val profiles = withApi { it.profiles() }
      c.store.activeServerId?.let { c.botNames.put(it, profiles) }
      val cron = runCatching { withApi { it.cronJobs() } }.getOrDefault(emptyList())
      Overview(status, profiles.sortedByDescending { it.isDefault }, cron)
    }.onSuccess { o -> _overview.value = o; loadAvatars(o.profiles.map { it.name }) }
      .onFailure { e -> _overview.update { it.copy(loading = false, error = e.message) } }
  }

  /**
   * Fetches each bot's avatar over the gateway socket. Best effort: a failed call keeps the picture
   * already shown, a `found: false` removes it, and another server's pictures are dropped first.
   */
  private fun loadAvatars(names: List<String>) = viewModelScope.launch {
    val server = c.store.activeServerId
    if (server != avatarServer) { avatarServer = server; _avatars.value = emptyMap() }
    val socket = runCatching { c.connection.socket() }.getOrNull() ?: return@launch
    val startedAt = avatarEdits
    val next = _avatars.value.filterKeys { it in names }.toMutableMap()
    /** What the server answered per bot (null: no picture), for the copy kept for notifications. */
    val read = HashMap<String, android.graphics.Bitmap?>()
    for (name in names.filter { it.isNotEmpty() }) {
      val res = runCatching {
        socket.call("profiles.get_asset", org.json.JSONObject().put("name", name).put("asset", "avatar"), timeoutMs = 15_000)
      }.getOrNull() ?: continue
      val bytes = com.jeiel85.caduceus.data.net.ProfileAvatar.bytes(res)
      if (bytes == null) { next.remove(name); read[name] = null; continue }
      withContext(Dispatchers.Default) { com.jeiel85.caduceus.data.net.ProfileAvatar.decode(bytes) }
        ?.let { next[name] = it.asImageBitmap(); read[name] = it }
    }
    // Kept on the phone for notifications raised while the app is closed, under the server it came from.
    if (server != null) {
      read.forEach { (p, b) -> cacheAvatar(server, p, b, since = startedAt) }
      // Bots deleted on the server keep no picture here. Only with a list in hand: an empty one is a failed load.
      if (names.isNotEmpty()) avatarCache.withLock { withContext(Dispatchers.IO) { c.botAvatars.keepOnly(server, names.toSet()) } }
    }
    if (c.store.activeServerId != server) return@launch
    // A picture changed or removed in the app while this load ran is newer than what the load read.
    // Read only now, with no suspension before the update: an edit made during the cache writes counts too.
    val edited = editedAt.filterValues { it > startedAt }.keys
    _avatars.update { cur ->
      edited.fold(next) { m, p -> m.also { cur[p]?.let { b -> it[p] = b } ?: it.remove(p) } }
    }
  }

  /** Bumped by every successful [setAvatar]; [editedAt] keeps the value per profile, so a load that started earlier keeps the edit. */
  private var avatarEdits = 0L
  private val editedAt = HashMap<String, Long>()
  /** One cache write at a time, so the edit check and the write it guards cannot interleave with another write. */
  private val avatarCache = kotlinx.coroutines.sync.Mutex()

  /**
   * Writes [profile]'s picture to the notification cache. A load passes [since] (the edit count when it
   * started) and is skipped for a profile edited after that; an edit passes null. [editedAt] is set
   * before an edit waits here, so an older load's write either lands first or is skipped.
   */
  private suspend fun cacheAvatar(server: String, profile: String, picture: android.graphics.Bitmap?, since: Long?) = avatarCache.withLock {
    if (since != null && (editedAt[profile] ?: 0L) > since) return@withLock
    withContext(Dispatchers.IO) { c.botAvatars.put(server, profile, picture) }
  }

  /**
   * Stores [jpeg] as [profile]'s avatar on the server (`profiles.set_asset`), or removes it when null.
   * The server's bot-avatar sync passes it on to the bot's Telegram profile within a few minutes.
   */
  suspend fun setAvatar(profile: String, jpeg: ByteArray?): Result<Unit> = runCatching {
    val socket = c.connection.socket()
    socket.call("profiles.set_asset", com.jeiel85.caduceus.data.net.ProfileAvatar.setParams(profile, jpeg), timeoutMs = 30_000)
    val shown = jpeg?.let { withContext(Dispatchers.Default) { com.jeiel85.caduceus.data.net.ProfileAvatar.decode(it) } }
    editedAt[profile] = ++avatarEdits
    _avatars.update { if (shown == null) it - profile else it + (profile to shown.asImageBitmap()) }
    c.store.activeServerId?.let { server -> cacheAvatar(server, profile, shown, since = null) }
    Unit
  }

  fun refreshSessions() = viewModelScope.launch {
    val s = _sessions.value
    val gen = ++generation
    _sessions.update { it.copy(loading = true, error = null) }
    runCatching { withApi { it.sessions(s.profile, PAGE, s.query.ifBlank { null }, archived = s.archived) } }
      .onSuccess { page ->
        if (gen != generation) return@onSuccess
        // Search results keep the server's ranking.
        _sessions.update { it.copy(items = if (s.query.isBlank()) page.items.pinnedFirst() else page.items, total = page.total, nextOffset = page.items.size, loading = false) }
      }
      .onFailure { e -> _sessions.update { it.copy(loading = false, error = e.message) } }
  }

  /** Appends the next page when the list is scrolled to its end. */
  fun loadMoreSessions() {
    val s = _sessions.value
    val total = s.total ?: return
    if (s.loading || s.loadingMore || s.nextOffset >= total) return
    val gen = generation
    _sessions.update { it.copy(loadingMore = true) }
    viewModelScope.launch {
      runCatching { withApi { it.sessions(s.profile, PAGE, null, offset = s.nextOffset, archived = s.archived) } }
        .onSuccess { page ->
          _sessions.update { st ->
            // A reload or filter change happened meanwhile: this page belongs to the old list.
            if (gen != generation) return@update st.copy(loadingMore = false)
            val seen = st.items.mapTo(HashSet()) { it.key }
            // Rows that shifted down show up twice; skip them but still advance the offset.
            // An empty page means the list shrank under us; stop asking.
            st.copy(
              items = (st.items + page.items.filter { it.key !in seen }).pinnedFirst(),
              nextOffset = st.nextOffset + page.items.size,
              total = if (page.items.isEmpty()) st.nextOffset else page.total, loadingMore = false,
            )
          }
        }
        .onFailure { e -> _sessions.update { it.copy(loadingMore = false, error = e.message) } }
    }
  }

  fun setQuery(q: String) {
    _sessions.update { it.copy(query = q) }
    searchJob?.cancel()
    searchJob = viewModelScope.launch { delay(350); refreshSessions() }
  }

  fun cronAction(job: CronJob, action: String, doneMessage: String? = null) = viewModelScope.launch {
    runCatching { withApi { it.cronAction(job.id, action, job.profile) } }
      .onSuccess { doneMessage?.let { _toast.value = it }; refreshOverview() }
      .onFailure { e -> _toast.value = e.message }
  }

  fun consumeToast() { _toast.value = null }

  fun renameSession(s: SessionSummary, title: String, done: String) = viewModelScope.launch {
    runCatching { withApi { it.renameSession(s.id, title, s.profile ?: _sessions.value.profile) } }
      .onSuccess { _toast.value = done; _sessions.update { st -> st.copy(items = st.items.map { if (it.key == s.key) it.copy(title = title) else it }) } }
      .onFailure { e -> _toast.value = e.message }
  }

  fun deleteSession(s: SessionSummary, done: String) = viewModelScope.launch {
    runCatching { withApi { it.deleteSession(s.id, s.profile ?: _sessions.value.profile) } }
      .onSuccess {
        _toast.value = done
        _sessions.update { st -> st.copy(items = st.items.filterNot { it.key == s.key }, total = st.total?.minus(1), nextOffset = (st.nextOffset - 1).coerceAtLeast(0)) }
      }
      .onFailure { e -> _toast.value = e.message }
  }

  /** Switches between the list and the archive. */
  fun showArchived(on: Boolean) {
    if (_sessions.value.archived == on) return
    _sessions.update { it.copy(archived = on, items = emptyList(), total = null, nextOffset = 0) }
    refreshSessions()
  }

  fun pinSession(s: SessionSummary, pinned: Boolean, done: String) = viewModelScope.launch {
    runCatching { withApi { it.setSessionFlags(s.id, s.profile ?: _sessions.value.profile, pinned = pinned) } }
      // Reloaded: the server decides where a pinned session stands in the list.
      .onSuccess { _toast.value = done; refreshSessions() }
      .onFailure { e -> _toast.value = e.message }
  }

  /** Archives a session, or brings it back: either way it leaves the list on screen. */
  fun archiveSession(s: SessionSummary, archived: Boolean, done: String) = viewModelScope.launch {
    runCatching { withApi { it.setSessionFlags(s.id, s.profile ?: _sessions.value.profile, archived = archived) } }
      .onSuccess {
        _toast.value = done
        _sessions.update { st -> st.copy(items = st.items.filterNot { it.key == s.key }, total = st.total?.minus(1), nextOffset = (st.nextOffset - 1).coerceAtLeast(0)) }
      }
      .onFailure { e -> _toast.value = e.message }
  }

  suspend fun cronRuns(job: CronJob) = withApi { it.cronRuns(job.id, profile = job.profile) }

  private companion object { const val PAGE = 50 }
}
