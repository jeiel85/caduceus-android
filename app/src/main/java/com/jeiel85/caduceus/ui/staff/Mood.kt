package com.jeiel85.caduceus.ui.staff

import com.jeiel85.caduceus.data.LinkState
import com.jeiel85.caduceus.ui.chat.ChatUiState
import com.jeiel85.caduceus.ui.chat.ChatViewModel

/**
 * What the staff acts out. One rule: a gesture stands for something the server said or the socket
 * showed. What is not known is [UNKNOWN], never a guess ("resting" is only said of a chat whose turn
 * is over, not of a whole server, which does not tell what its other chats do).
 */
enum class Mood(val pose: String) {
  /** Nothing runs here. */
  REST("rest"),
  /** A turn runs and no word or tool has come yet. */
  THINK("think"),
  /** At least one tool (or board task) runs now. */
  WORK("work"),
  /** The reply is arriving. */
  WRITE("write"),
  /** The agent is stopped until the user answers. */
  ASK("ask"),
  /** A connection is being made, step by step. */
  LINK("link"),
  /** The connection is down, or the gateway is not running. */
  LOST("lost"),
  UNKNOWN("unknown"),
}

/** [lit]: how much of the rod is lit from the foot while connecting, 0..1. */
data class AgentState(val mood: Mood, val lit: Float = 1f)

object Moods {
  /** An open conversation. The link comes first: what a dropped socket last said may be over by now. */
  fun of(s: ChatUiState): AgentState = when {
    s.reconnecting -> AgentState(Mood.LOST)
    s.connecting -> AgentState(Mood.LINK, .5f)
    // Refused, not cut off: the server answers, and this conversation is not one the app can speak for.
    s.errorCode == ChatViewModel.KANBAN_OWNED || s.errorCode == ChatViewModel.RESUME_REFUSED -> AgentState(Mood.UNKNOWN)
    s.errorCode != null -> AgentState(Mood.LOST)
    s.approval != null || s.clarify != null -> AgentState(Mood.ASK)
    !s.busy -> AgentState(Mood.REST)
    s.messages.any { m -> m.streaming && m.tools.any { !it.done } } -> AgentState(Mood.WORK)
    s.messages.lastOrNull { it.streaming }?.text?.isNotEmpty() == true -> AgentState(Mood.WRITE)
    else -> AgentState(Mood.THINK)
  }

  /** The whole server. [gateway]: whether its gateway runs, null before the server told; [running]: board tasks running now. */
  fun of(link: LinkState, gateway: Boolean?, running: Int): AgentState = when (link) {
    is LinkState.Idle -> AgentState(Mood.UNKNOWN)
    is LinkState.Connecting -> AgentState(Mood.LINK, step(link.step))
    is LinkState.Failed -> AgentState(Mood.LOST)
    is LinkState.Online -> when (gateway) {
      null -> AgentState(Mood.UNKNOWN)
      false -> AgentState(Mood.LOST)
      true -> AgentState(if (running > 0) Mood.WORK else Mood.REST)
    }
  }

  /** The steps of `Connection.connect`, in order: tunnel, address, sign-in, status. */
  fun step(name: String): Float = when (name) { "ssh" -> .22f; "http" -> .42f; "auth" -> .64f; "status" -> .86f; else -> .3f }
}
