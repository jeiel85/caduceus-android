package com.jeiel85.caduceus.push

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.CronJob
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.net.ApiException
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.store.ServerStore
import com.jeiel85.caduceus.watch.ActivityScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Settings > Notifications > "Every alert through ntfy" (docs/DECISIONS.md D-017): keeps each saved
 * server's Hermes in step with the switch and the ntfy endpoint. On: every profile can post to ntfy
 * and every cron job also delivers to this phone's topic. Off: what the app added is taken out.
 */
class NtfySync(
  private val prefs: SharedPreferences,
  private val store: ServerStore,
  private val http: OkHttpClient,
  private val live: Connection?,
  /** The endpoint the distributor handed out, as a target; null while there is none. */
  private val target: () -> NtfyTarget?,
) {
  private val lock = Mutex()
  private val _version = MutableStateFlow(0)
  /** Bumped on every change, so Settings redraws. */
  val version: StateFlow<Int> = _version.asStateFlow()
  private val _busy = MutableStateFlow(false)
  val busy: StateFlow<Boolean> = _busy.asStateFlow()

  /** The switch: null until the user (or the first connect with ntfy installed) decides. */
  val enabled: Boolean? get() = if (prefs.contains(KEY_ON)) prefs.getBoolean(KEY_ON, false) else null

  fun setEnabled(on: Boolean) {
    prefs.edit().putBoolean(KEY_ON, on).apply()
    _version.value++
  }

  /**
   * "Chat alerts" (D-018): Hermes also tells this phone through ntfy when a chat answer is done or the
   * agent waits for an approval or a question. Off by default: unlike cron results, what it sends is
   * about the user's own chats.
   */
  val hooks: Boolean get() = prefs.getBoolean(KEY_HOOKS, false)

  fun setHooks(context: Context, on: Boolean) {
    prefs.edit().putBoolean(KEY_HOOKS, on).apply()
    _version.value++
    if (enabled == true && target() != null) request(context)
  }

  fun record(serverId: String): NtfyRecord? = NtfyRecord.decode(prefs.getString(REC + serverId, null))
  /** Why the last pass on [serverId] did not finish: a [Connection.failureCode], "auth", or the server's words. */
  fun error(serverId: String): String? = prefs.getString(ERR + serverId, null)

  /**
   * Whether [server] still has something to change: on without a record for the current endpoint or
   * after a pass that broke off, or off with something left. What the server refused is not retried
   * here (it would refuse again); the 15-minute check and the next connect try it once more.
   */
  fun pending(server: ServerConfig): Boolean {
    val rec = record(server.id)
    return when (enabled) {
      true -> target()?.let { t -> rec == null || rec.topic != t.topic || rec.server != t.server || error(server.id) != null || rec.hooksOn != hooks } ?: false
      false -> rec != null
      null -> false
    }
  }

  /** On, or off with something still to take back on a server: the 15-minute pass has work. */
  fun needsUpkeep(): Boolean = enabled == true || prefs.all.keys.any { it.startsWith(REC) }

  /** The switch turned on: register with the distributor, or set up the servers if already registered. */
  fun turnOn(context: Context) {
    setEnabled(true)
    ActivityScheduler.sync(context)
    if (target() != null) request(context)
    else UnifiedPush.distributors(context).firstOrNull()?.let { UnifiedPush.register(context, it, context.getString(R.string.ntfy_register_description)) }
  }

  /** The switch turned off: take back what was added; the distributor is let go once that is done. */
  fun turnOff(context: Context) {
    setEnabled(false)
    request(context)
    ActivityScheduler.sync(context)
  }

  /**
   * The app came online to [server]. The first time ntfy is installed it turns the switch on, as
   * Homebase does; afterwards it brings this server in step (a new profile or new jobs).
   */
  suspend fun connected(context: Context, server: ServerConfig, api: HermesApi) {
    when (enabled) {
      null -> if (UnifiedPush.distributors(context).isNotEmpty()) turnOn(context)
      else -> syncServer(server, api)
    }
  }

  /**
   * One server through an API that is already signed in. [jobs] the caller just read, so the
   * 15-minute check adds the new ones without a second read. Failures are kept for Settings.
   */
  suspend fun syncServer(server: ServerConfig, api: HermesApi, jobs: List<CronJob>? = null) = lock.withLock {
    val on = enabled
    val t = target()
    val before = record(server.id)
    if (!(on == true && t != null) && !(on == false && before != null)) return@withLock
    _busy.value = true
    try {
      // Changed and saved in one blocking block: a cancelled pass never forgets what it already wrote.
      withContext(Dispatchers.IO) {
        try {
          val setup = NtfySetup(api)
          val next = if (on == true && t != null) setup.apply(t, before, jobs, hooks) else setup.remove(before!!)
          save(server.id, next, null)
        } catch (e: NtfySetup.Partial) {
          save(server.id, e.record, code(e.cause ?: e))
        } catch (e: Exception) {
          save(server.id, before, code(e))
        }
      }
    } finally {
      _busy.value = false
    }
  }

  /**
   * Every saved server that has something to change, signing in on its own where the app is not
   * online to it (SSH tunnels included: this runs after the user flipped the switch or the endpoint
   * changed). True when every server is in step.
   *
   * [upkeep]: the 15-minute pass while cron-result alerts are off. Every server with something on it
   * is visited, in step or not, so jobs created since get the topic; SSH tunnels are skipped as in
   * the cron check (too heavy every 15 minutes).
   */
  suspend fun syncAll(upkeep: Boolean = false, stopped: () -> Boolean = { false }): Boolean {
    val servers = store.servers.value
    // A server deleted from the app can no longer be changed; its record would only show forever.
    prefs.all.keys.filter { (it.startsWith(REC) || it.startsWith(ERR)) && it.substringAfter('.') !in servers.map(ServerConfig::id) }
      .takeIf { it.isNotEmpty() }?.let { gone -> prefs.edit().apply { gone.forEach(::remove) }.apply(); _version.value++ }
    var allDone = true
    for (server in servers) {
      if (stopped()) return false
      if (upkeep) {
        if (server.ssh != null || !(pending(server) || (enabled == true && target() != null) || record(server.id) != null)) continue
      } else if (!pending(server)) continue
      val shared = (live?.state?.value as? LinkState.Online)?.takeIf { it.server.id == server.id }?.let { live.api }
      val own = if (shared == null) Connection(http, store) else null
      try {
        val api = shared ?: run {
          val result = own!!.connect(server)
          val failure = (own.state.value as? LinkState.Failed)
          if (result.isFailure || own.api == null) {
            withContext(Dispatchers.IO) { save(server.id, record(server.id), failure?.code ?: "unreachable") }
            null
          } else own.api
        }
        if (api != null) syncServer(server, api)
      } catch (e: CancellationException) {
        throw e
      } finally {
        own?.disconnect()
      }
      if (pending(server)) allDone = false
    }
    return allDone
  }

  /** Off and nothing left on any server: the distributor can drop this phone's topic. */
  fun cleanedUp(): Boolean = enabled == false && prefs.all.keys.none { it.startsWith(REC) }

  private fun save(serverId: String, rec: NtfyRecord?, err: String?) {
    prefs.edit().apply {
      if (rec == null) remove(REC + serverId) else putString(REC + serverId, rec.encode())
      if (err == null) remove(ERR + serverId) else putString(ERR + serverId, err)
    }.commit()
    if (err != null) Log.w(TAG, "ntfy setup on a saved server stopped: $err")
    _version.value++
  }

  private fun code(e: Throwable): String = when {
    e is ApiException && e.code == 401 -> "auth"
    e is ApiException -> "http_${e.code}"
    else -> Connection.failureCode(e) ?: "unreachable"
  }

  companion object {
    private const val TAG = "NtfySync"
    private const val KEY_ON = "on"
    private const val KEY_HOOKS = "hooks"
    private const val REC = "rec."
    private const val ERR = "err."
    private const val WORK_NAME = "ntfy_sync"

    /** Runs [syncAll] in the background as soon as there is a network; queued after one already running. */
    fun request(context: Context) {
      val work = OneTimeWorkRequestBuilder<NtfySyncWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
      WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }
  }
}

class NtfySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    val sync = applicationContext.container.ntfySync
    val done = sync.syncAll { isStopped }
    if (sync.cleanedUp()) {
      if (PushState(applicationContext).token != null) UnifiedPush.unregister(applicationContext)
      ActivityScheduler.sync(applicationContext)
    }
    // A server that was down is tried again a few times; after that the 15-minute check and the next
    // connect from the app pick it up.
    return if (done || runAttemptCount >= 3) Result.success() else Result.retry()
  }
}
