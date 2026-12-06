package com.jeiel85.caduceus.ui.chat

import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.RpcEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The gateway sessions the open chats hold, and when a left chat may close its own (D-031).
 *
 * Hermes' `session.close` tears the agent down at once, a turn in progress included: its reply and
 * every later one in that conversation are lost ("Hermes couldn't save this conversation"). A chat
 * left while the bot works therefore closes its session only once the turn ends, and only if no
 * chat holds the same live session by then or is resuming its conversation (a resume of a live
 * conversation reuses that session).
 */
internal object LiveSessions {
  private val holders = HashMap<String, Int>()
  /** Stored conversation id → resumes of it still waiting for their answer. */
  private val opening = HashMap<String, Int>()
  /** Live session id → whether a turn runs in it, as last told by the gateway or a send. */
  private val turns = HashMap<String, MutableStateFlow<Boolean>>()
  /** A close is decided and sent while no resume can start in between. */
  private val closing = Mutex()

  @Synchronized fun hold(sid: String) { holders[sid] = (holders[sid] ?: 0) + 1 }

  @Synchronized fun release(sid: String) {
    val n = (holders[sid] ?: return) - 1
    if (n <= 0) holders.remove(sid) else holders[sid] = n
  }

  @Synchronized fun held(sid: String): Boolean = (holders[sid] ?: 0) > 0

  @Synchronized private fun bumpOpening(storedId: String, by: Int) {
    val n = (opening[storedId] ?: 0) + by
    if (n <= 0) opening.remove(storedId) else opening[storedId] = n
  }

  @Synchronized private fun isOpening(storedId: String): Boolean = (opening[storedId] ?: 0) > 0

  /** Whether a turn runs in [sid]. */
  @Synchronized fun turn(sid: String): MutableStateFlow<Boolean> = turns.getOrPut(sid) { MutableStateFlow(false) }

  @Synchronized private fun forget(sid: String) {
    if ((holders[sid] ?: 0) == 0) turns.remove(sid)
  }

  /**
   * Runs [call], a resume of [storedId] (null: a new session, which no closer can be after), counting
   * it as opening until [opened] (which holds the live session it got) has run, so a left chat's
   * deferred close cannot slip in between the resume and the hold.
   */
  suspend fun <T> open(storedId: String?, call: suspend () -> T, opened: (T) -> Unit): T {
    if (storedId == null) return call().also(opened)
    closing.withLock { bumpOpening(storedId, 1) }
    try {
      return call().also(opened)
    } finally {
      bumpOpening(storedId, -1)
    }
  }

  /**
   * Follows the turns of [sid] in [events] from now on, until the returned job is cancelled. It is
   * subscribed before this returns, so an end that comes while a chat is being left is not missed.
   */
  @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
  fun track(sid: String, events: Flow<RpcEvent>, scope: CoroutineScope): Job =
    scope.launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
      events.collect { ev ->
        if (ev.sessionId != sid) return@collect
        when (ev.type) {
          "message.start" -> turn(sid).value = true
          in TURN_END -> turn(sid).value = false
        }
      }
    }

  /**
   * Closes [sid] with [close] when it is safe: once no turn runs in it ([turn]). Leaves it open (the
   * gateway's own reapers end it later) when the link closes first, when the turn outlasts [waitMs],
   * or when by then another chat holds the session or is resuming [storedId]. Returns whether it was closed.
   */
  suspend fun closeAfterTurn(
    sid: String,
    storedId: String?,
    link: Flow<HermesSocket.State>,
    waitMs: Long,
    close: suspend () -> Unit,
  ): Boolean {
    val running = turn(sid)
    try {
      if (running.value) {
        val ended = withTimeoutOrNull(waitMs) {
          merge(running.filter { !it }.map { true }, link.filter { it == HermesSocket.State.CLOSED }.map { false }).first()
        }
        if (ended != true) return false
      }
      return closing.withLock {
        if (held(sid) || (storedId != null && isOpening(storedId))) {
          false
        } else {
          close()
          true
        }
      }
    } finally {
      forget(sid)
    }
  }

  private val TURN_END = setOf("message.complete", "error")
}
