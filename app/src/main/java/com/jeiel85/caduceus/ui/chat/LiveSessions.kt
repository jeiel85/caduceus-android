package com.jeiel85.caduceus.ui.chat

import com.jeiel85.caduceus.data.net.HermesSocket
import com.jeiel85.caduceus.data.net.RpcEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The gateway sessions the open chats hold, and when a left chat may close its own (D-031).
 *
 * Hermes' `session.close` tears the agent down at once, a turn in progress included: its reply and
 * every later one in that conversation are lost ("Hermes couldn't save this conversation"). A chat
 * left while the bot works therefore closes its session only once the turn ends, and only if no
 * chat opened since holds the same live session (a resume of a live conversation reuses it).
 */
internal object LiveSessions {
  private val holders = HashMap<String, Int>()

  @Synchronized fun hold(sid: String) { holders[sid] = (holders[sid] ?: 0) + 1 }

  @Synchronized fun release(sid: String) {
    val n = (holders[sid] ?: return) - 1
    if (n <= 0) holders.remove(sid) else holders[sid] = n
  }

  @Synchronized fun held(sid: String): Boolean = (holders[sid] ?: 0) > 0

  /**
   * Closes [sid] with [close] when it is safe: at once if no turn is [running], else when [events]
   * report the turn's end. Leaves it open (the gateway's own reapers end it later) when the link
   * closes first, when the turn outlasts [waitMs], or when another chat holds it by then.
   * Returns whether it was closed.
   */
  suspend fun closeAfterTurn(
    sid: String,
    running: Boolean,
    events: Flow<RpcEvent>,
    link: Flow<HermesSocket.State>,
    waitMs: Long,
    close: suspend () -> Unit,
  ): Boolean {
    if (running) {
      val ended = withTimeoutOrNull(waitMs) {
        merge(
          events.filter { it.sessionId == sid && it.type in TURN_END }.map { true },
          link.filter { it == HermesSocket.State.CLOSED }.map { false },
        ).first()
      }
      if (ended != true) return false
    }
    if (held(sid)) return false
    close()
    return true
  }

  private val TURN_END = setOf("message.complete", "error")
}
