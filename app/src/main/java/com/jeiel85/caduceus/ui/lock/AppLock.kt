package com.jeiel85.caduceus.ui.lock

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import com.jeiel85.caduceus.ui.kit.LightButton
import com.jeiel85.caduceus.ui.kit.SwitchRow
import com.jeiel85.caduceus.ui.kit.Words
import com.jeiel85.caduceus.ui.staff.AgentState
import com.jeiel85.caduceus.ui.staff.Mood
import com.jeiel85.caduceus.ui.staff.Staff
import com.jeiel85.caduceus.ui.theme.lume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The app lock (docs/DECISIONS.md D-026): with it on, the screens stay behind the phone's own unlock
 * (fingerprint, face, or the screen lock's PIN) when the app starts and after it was away for
 * [GRACE_MS]. Only what the app shows is locked: notifications arrive as before.
 */
class AppLock(private val prefs: SharedPreferences, private val now: () -> Long = android.os.SystemClock::elapsedRealtime) {
  private val _locked = MutableStateFlow(prefs.getBoolean(KEY, false))
  val locked: StateFlow<Boolean> = _locked.asStateFlow()
  private var leftAt: Long? = null

  var enabled: Boolean
    get() = prefs.getBoolean(KEY, false)
    set(on) {
      prefs.edit().putBoolean(KEY, on).apply()
      // Turned on from inside the app: it is open now, and locks the next time it was away.
      if (!on) _locked.value = false
    }

  /** The app left the screen. */
  fun onStop() { if (leftAt == null) leftAt = now() }

  /** The app is back: locked when it was away long enough. A short trip (a photo picker, the unlock prompt itself) is not. */
  fun onStart() {
    val left = leftAt ?: return
    leftAt = null
    if (enabled && now() - left >= GRACE_MS) _locked.value = true
  }

  fun unlocked() { _locked.value = false }

  companion object {
    private const val KEY = "app_lock"
    const val GRACE_MS = 60_000L

    /** A lock needs something to unlock with: a screen lock set on the phone. */
    fun available(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /**
     * Keeps the app's last screen out of the Recents list while the lock is on. Android 13 and later
     * can hide just that preview; before it the only way is the secure-window flag, which also stops
     * screenshots of the app for as long as the lock is on.
     */
    fun applyTo(activity: Activity, on: Boolean) {
      if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!on)
      else if (on) activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
      else activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
  }
}

/**
 * Asks for the phone's own unlock (docs/DECISIONS.md D-026): fingerprint or face, or the screen lock's
 * PIN, pattern or password. The platform prompt takes both from Android 11; before that the system's
 * confirm-credential screen is used, which needs no biometric API. The result is false for a cancel,
 * an error, or a phone with no screen lock.
 */
@Composable
fun rememberUnlock(title: String): ((Boolean) -> Unit) -> Unit {
  val activity = LocalActivity.current
  val waiting = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
  val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
    waiting[0]?.invoke(r.resultCode == Activity.RESULT_OK)
    waiting[0] = null
  }
  return remember(activity, title) {
    ask@{ onResult ->
      val a = activity ?: return@ask onResult(false)
      if (Build.VERSION.SDK_INT >= 30) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
          override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onResult(true)
          override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onResult(false)
        }
        runCatching {
          BiometricPrompt.Builder(a).setTitle(title)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build().authenticate(CancellationSignal(), a.mainExecutor, callback)
        }.onFailure { onResult(false) }
        return@ask
      }
      @Suppress("DEPRECATION")
      val intent = a.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, null)
      if (intent == null) onResult(false) else { waiting[0] = onResult; confirm.launch(intent) }
    }
  }
}

/** Shown in place of the whole app while it is locked. */
@Composable
fun LockScreen(lock: AppLock) {
  val activity = LocalActivity.current
  val context = LocalContext.current
  val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  val unlock = rememberUnlock(stringResource(R.string.lock_prompt))
  // One prompt at a time, and a cancelled one is not asked again by the resume its own closing causes
  // (before Android 11 the unlock is a screen of its own, so the app resumes when it closes).
  val asking = remember { booleanArrayOf(false) }
  val skipResume = remember { booleanArrayOf(false) }
  val ask = ask@{
    if (asking[0] || !lock.locked.value) return@ask
    // The screen lock was removed from the phone: nothing is left to unlock with, so the app opens.
    if (!AppLock.available(context)) { lock.unlocked(); return@ask }
    asking[0] = true
    unlock { ok ->
      asking[0] = false
      if (ok) lock.unlocked()
      else if (!owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) skipResume[0] = true
    }
  }
  // Asks by itself each time the locked app comes to the front; the button asks again after a cancel.
  LifecycleResumeEffect(Unit) {
    if (skipResume[0]) skipResume[0] = false else ask()
    onPauseOrDispose { }
  }
  BackHandler { activity?.moveTaskToBack(true) }
  val c = lume
  Column(Modifier.fillMaxSize().background(c.ground).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
    Staff(AgentState(Mood.UNKNOWN), Modifier.fillMaxWidth().height(420.dp))
    Column(Modifier.padding(horizontal = 32.dp).padding(bottom = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
      Words(stringResource(R.string.lock_locked), style = MaterialTheme.typography.headlineMedium, align = TextAlign.Center, title = true)
      LightButton(stringResource(R.string.lock_unlock), { ask() }, Modifier.widthIn(min = 200.dp))
    }
  }
}

/** The settings switch. Turning it on asks for the unlock once, so a lock that cannot be opened is never set. */
@Composable
fun AppLockSetting() {
  val context = LocalContext.current
  val lock = context.container.appLock
  val activity = LocalActivity.current
  var on by remember { mutableStateOf(lock.enabled) }
  var available by remember { mutableStateOf(AppLock.available(context)) }
  // Back from the system settings, where a screen lock may just have been set.
  LifecycleResumeEffect(Unit) { available = AppLock.available(context); onPauseOrDispose { } }
  val unlock = rememberUnlock(stringResource(R.string.lock_prompt))
  SwitchRow(
    stringResource(R.string.lock_title), on,
    { want ->
      if (!want) {
        lock.enabled = false; on = false
        activity?.let { AppLock.applyTo(it, false) }
      } else unlock { ok ->
        if (ok) {
          lock.enabled = true; on = true
          activity?.let { AppLock.applyTo(it, true) }
        }
      }
    },
    body = stringResource(if (!available && !on) R.string.lock_unavailable else R.string.lock_caption), enabled = on || available,
  )
}
