package com.jeiel85.caduceus.data

import kotlinx.coroutines.launch

/** One line of a saved server's connection check: what was tried and how it went. */
data class CheckStep(
  val stage: Stage,
  /** Null: not tried, because an earlier stage failed. */
  val ok: Boolean?,
  /** The Hermes version, a round trip in ms, or the gateway's own words for a failure. */
  val detail: String = "",
) {
  enum class Stage { REACH, SIGN_IN, API, GATEWAY }
}

/** A check of one saved server (settings): running, or its [steps] once done. */
data class CheckResult(
  val serverId: String,
  val serverName: String,
  val running: Boolean,
  val steps: List<CheckStep> = emptyList(),
  /** The connect failure, for the reason in the user's language (`failureText`). */
  val failure: LinkState.Failed? = null,
)

/** What one check found: where the connect ended and, online, the API round trip and why the chat socket did not open. */
data class CheckProbe(val link: LinkState, val apiMs: Long? = null, val gatewayError: String? = null)

/**
 * Runs the settings' connection checks one at a time. The app holds one connection, so a check
 * connects to the server it checks; when the last check is over, the server that was in use
 * before comes back. A check closed while it ran still finishes, without touching the dialog of
 * a check started after it.
 *
 * Called from one thread (the main one, through [scope]). [probe] connects to the server and
 * measures; [goBack] reconnects to a server by id.
 */
class ConnectionChecker(
  private val scope: kotlinx.coroutines.CoroutineScope,
  private val active: () -> String?,
  private val probe: suspend (com.jeiel85.caduceus.data.model.ServerConfig) -> CheckProbe,
  private val goBack: suspend (String) -> Unit,
) {
  private val _check = kotlinx.coroutines.flow.MutableStateFlow<CheckResult?>(null)
  /** The check whose dialog is open. */
  val check: kotlinx.coroutines.flow.StateFlow<CheckResult?> = _check

  /** Number of the check on screen (0: none) and of the last one started. */
  private var shown = 0
  private var started = 0
  private var last: kotlinx.coroutines.Job? = null
  /** The server in use before the first check of a row of checks; [away] while one of them runs. */
  private var home: String? = null
  private var away = false

  fun start(server: com.jeiel85.caduceus.data.model.ServerConfig) {
    if (_check.value?.running == true) return
    val run = ++started
    shown = run
    _check.value = CheckResult(server.id, server.name, running = true)
    val before = last
    last = scope.launch {
      // A check that was closed is still connecting: two connects at once would end on either server.
      before?.join()
      if (!away) { home = active(); away = true }
      val found = runCatching { probe(server) }.getOrElse { e ->
        if (e is kotlinx.coroutines.CancellationException) throw e
        CheckProbe(LinkState.Failed(server, e.message ?: e.javaClass.simpleName))
      }
      if (run == shown) {
        _check.value = _check.value?.copy(
          running = false, steps = ConnectionCheck.steps(found.link, found.apiMs, found.gatewayError), failure = found.link as? LinkState.Failed,
        )
      }
      // Another check is waiting: it goes back when it is done.
      if (run == started) {
        away = false
        home?.takeIf { it != server.id }?.let { goBack(it) }
      }
    }
  }

  /** The user picked a server while a check ran: that choice stands, and no check goes back afterwards. */
  fun stay() { home = null }

  /** The dialog was closed; a running check finishes unseen. */
  fun dismiss() {
    shown = 0
    _check.value = null
  }
}

object ConnectionCheck {
  /**
   * The stages of a finished connect attempt. [link] is where it ended; when it ended online,
   * [apiMs] is one status round trip and [gatewayError] why the chat socket did not open (null: it did).
   */
  fun steps(link: LinkState, apiMs: Long? = null, gatewayError: String? = null): List<CheckStep> = when (link) {
    is LinkState.Online -> listOf(
      CheckStep(CheckStep.Stage.REACH, true, link.version),
      CheckStep(CheckStep.Stage.SIGN_IN, true),
      CheckStep(CheckStep.Stage.API, apiMs != null, apiMs?.let { "$it ms" }.orEmpty()),
      CheckStep(CheckStep.Stage.GATEWAY, gatewayError == null, gatewayError.orEmpty()),
    )
    is LinkState.Failed -> {
      // A refused sign-in means the server answered; anything else stopped before or at the server itself.
      val signIn = link.code?.startsWith("auth_") == true
      listOf(
        CheckStep(CheckStep.Stage.REACH, signIn),
        CheckStep(CheckStep.Stage.SIGN_IN, if (signIn) false else null),
        CheckStep(CheckStep.Stage.API, null),
        CheckStep(CheckStep.Stage.GATEWAY, null),
      )
    }
    else -> emptyList()
  }
}
