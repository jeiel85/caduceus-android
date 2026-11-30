package com.jeiel85.caduceus.watch

import com.jeiel85.caduceus.data.Connection
import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.net.HermesApi
import com.jeiel85.caduceus.data.store.ServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * A signed-in [HermesApi] for one saved server from the background (an ntfy event, a worker): the
 * app's own link when it is online to that server, else a short link of its own. Servers behind an
 * SSH tunnel are not reached this way (opening a tunnel for a notification is too heavy); [use]
 * does not run its block for them.
 */
class ServerLink(private val http: OkHttpClient, private val store: ServerStore, private val live: Connection?) {
  /** The saved servers worth asking, the active one first. */
  fun candidates(): List<ServerConfig> {
    val active = store.activeServerId
    return store.servers.value.filter { it.ssh == null }.sortedByDescending { it.id == active }
  }

  /** Runs [block] with the API of [server]; null when there is no way in (tunnel, offline, signed out). */
  suspend fun <T> use(server: ServerConfig, block: (HermesApi) -> T?): T? {
    if (server.ssh != null) return null
    val shared = (live?.state?.value as? LinkState.Online)?.takeIf { it.server.id == server.id }?.let { live.api }
    if (shared != null) return withContext(Dispatchers.IO) { block(shared) }
    val own = Connection(http, store)
    try {
      if (own.connect(server).isFailure) return null
      val api = own.api ?: return null
      return withContext(Dispatchers.IO) { block(api) }
    } finally {
      own.disconnect()
    }
  }
}
