package com.jeiel85.caduceus.push

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The UnifiedPush registration: token, distributor package and the endpoint it handed out. */
class PushState(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("push", Context.MODE_PRIVATE)

  val token: String? get() = prefs.getString(KEY_TOKEN, null)
  val distributor: String? get() = prefs.getString(KEY_DISTRIBUTOR, null)
  val endpoint: String? get() = prefs.getString(KEY_ENDPOINT, null)
  /** Whether the distributor refused the last registration (shown in Settings until the next attempt). */
  val failed: Boolean get() = prefs.getBoolean(KEY_FAILED, false)

  /**
   * A random topic for Hermes' own ntfy subscription (its platform needs one to start). Kept apart
   * from the push topic so nothing the phone receives can be read back as a prompt to the agent.
   */
  val inboxTopic: String get() = prefs.getString(KEY_INBOX, null) ?: ("hermes-in-" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)).also {
    prefs.edit().putString(KEY_INBOX, it).apply()
  }

  fun startRegistration(token: String, distributor: String) {
    prefs.edit().putString(KEY_TOKEN, token).putString(KEY_DISTRIBUTOR, distributor).remove(KEY_ENDPOINT).remove(KEY_FAILED).commit()
    bump()
  }

  fun setEndpoint(endpoint: String) {
    prefs.edit().putString(KEY_ENDPOINT, endpoint).remove(KEY_FAILED).commit()
    bump()
  }

  fun registrationFailed() {
    prefs.edit().remove(KEY_TOKEN).remove(KEY_DISTRIBUTOR).remove(KEY_ENDPOINT).putBoolean(KEY_FAILED, true).commit()
    bump()
  }

  fun clear() {
    prefs.edit().remove(KEY_TOKEN).remove(KEY_DISTRIBUTOR).remove(KEY_ENDPOINT).remove(KEY_FAILED).commit()
    bump()
  }

  companion object {
    private const val KEY_TOKEN = "token"
    private const val KEY_DISTRIBUTOR = "distributor"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_FAILED = "failed"
    private const val KEY_INBOX = "inbox"

    private val _version = MutableStateFlow(0)
    /** Bumped on every change, so Settings redraws when the distributor answers. */
    val version: StateFlow<Int> = _version.asStateFlow()
    private fun bump() { _version.value++ }
  }
}
