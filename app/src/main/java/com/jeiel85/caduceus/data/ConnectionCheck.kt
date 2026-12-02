package com.jeiel85.caduceus.data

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
