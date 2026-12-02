package com.jeiel85.caduceus.ui.admin

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.McpServer
import com.jeiel85.caduceus.data.model.PairedUser
import com.jeiel85.caduceus.data.model.Pairing
import com.jeiel85.caduceus.data.model.PairingRequest
import com.jeiel85.caduceus.data.model.Platform
import com.jeiel85.caduceus.data.model.Skill
import com.jeiel85.caduceus.data.model.SystemStats
import com.jeiel85.caduceus.data.model.UpdateInfo
import com.jeiel85.caduceus.data.model.Usage
import com.jeiel85.caduceus.data.net.HermesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One loadable section: data, loading flag and the last error. */
data class Section<T>(val data: T? = null, val loading: Boolean = false, val error: String? = null)

/**
 * Server management screens (the parts of the web dashboard that are useful from a phone,
 * docs/DESIGN.md §3.6). Each section loads on demand and reports its own error.
 */
class AdminViewModel(app: Application) : AndroidViewModel(app) {
  private val connection = app.container.connection

  val usage = MutableStateFlow(Section<Usage>())
  val usageDays = MutableStateFlow(7)
  val system = MutableStateFlow(Section<Pair<SystemStats, UpdateInfo?>>())
  val platforms = MutableStateFlow(Section<List<Platform>>())
  val pairing = MutableStateFlow(Section<Pairing>())
  val skills = MutableStateFlow(Section<List<Skill>>())
  val skillsProfile = MutableStateFlow<String?>(null)
  val mcp = MutableStateFlow(Section<List<McpServer>>())
  val logs = MutableStateFlow(Section<List<String>>())
  val logFile = MutableStateFlow("agent")
  val logLevel = MutableStateFlow<String?>(null)

  private val _toast = MutableStateFlow<String?>(null)
  val toast: StateFlow<String?> = _toast.asStateFlow()
  fun consumeToast() { _toast.value = null }

  companion object {
    /** A [toast] value: the action needs a connection (the screen shows it in its own words). */
    const val OFFLINE = "\u0000offline"
  }

  init {
    viewModelScope.launch {
      var serverId: String? = null
      connection.state.collect {
        if (it !is LinkState.Online) return@collect
        // Another server: what was loaded describes the previous one.
        if (serverId != null && serverId != it.server.id) reset()
        serverId = it.server.id
        loadPairing()
      }
    }
  }

  private fun reset() {
    usage.value = Section(); system.value = Section(); platforms.value = Section(); pairing.value = Section()
    skills.value = Section(); skillsProfile.value = null; mcp.value = Section(); logs.value = Section()
  }

  private fun <T> load(target: MutableStateFlow<Section<T>>, block: (HermesApi) -> T) = viewModelScope.launch {
    target.update { it.copy(loading = true, error = null) }
    val api = connection.api
    if (api == null) {
      target.update { it.copy(loading = false, error = "offline") }
      return@launch
    }
    runCatching { withContext(Dispatchers.IO) { block(api) } }
      .onSuccess { d -> target.value = Section(d) }
      .onFailure { e -> target.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) } }
  }

  /** [fail] runs when nothing was changed: not connected, or the server refused. */
  private fun act(done: String?, then: () -> Unit, fail: () -> Unit = {}, block: (HermesApi) -> Unit) = viewModelScope.launch {
    val api = connection.api
    if (api == null) {
      // The Manage tab opens offline too: say so instead of doing nothing.
      _toast.value = OFFLINE
      fail()
      return@launch
    }
    runCatching { withContext(Dispatchers.IO) { block(api) } }
      .onSuccess { done?.let { _toast.value = it }; then() }
      .onFailure { e -> _toast.value = e.message ?: e.javaClass.simpleName; fail() }
  }

  fun loadUsage(days: Int = usageDays.value) { usageDays.value = days; load(usage) { it.usage(days) } }

  fun loadSystem() = load(system) { api -> api.systemStats() to runCatching { api.updateCheck() }.getOrNull() }

  fun restartGateway(done: String) = act(done, { loadSystem() }) { it.restartGateway() }

  fun loadPlatforms() { load(platforms) { it.platforms() }; loadPairing() }

  fun loadPairing() = load(pairing) { it.pairing() }

  fun approve(r: PairingRequest, done: String) = act(done, { loadPairing() }) { it.approvePairing(r) }

  fun revoke(u: PairedUser, done: String) = act(done, { loadPairing() }) { it.revokePairing(u) }

  fun loadSkills(profile: String? = skillsProfile.value) { skillsProfile.value = profile; load(skills) { it.skills(profile) } }

  fun setSkill(s: Skill, enabled: Boolean) {
    // Optimistic: flip locally; a failure puts this skill's switch back.
    skills.update { sec -> sec.copy(data = sec.data?.map { if (it.name == s.name) it.copy(enabled = enabled) else it }) }
    act(null, {}, fail = {
      skills.update { sec -> sec.copy(data = sec.data?.map { if (it.name == s.name) it.copy(enabled = s.enabled) else it }) }
    }) { it.setSkillEnabled(s.name, enabled, skillsProfile.value) }
  }

  fun loadMcp() = load(mcp) { it.mcpServers() }

  fun setMcp(s: McpServer, enabled: Boolean, done: String) = act(done, { loadMcp() }) { it.setMcpEnabled(s.name, enabled) }

  fun loadLogs(file: String = logFile.value, level: String? = logLevel.value) {
    logFile.value = file; logLevel.value = level
    load(logs) { it.logs(file, 300, level) }
  }
}
