package com.jeiel85.caduceus.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.google.android.play.core.install.InstallException
import com.google.android.play.core.install.model.InstallErrorCode
import com.google.android.play.core.install.model.UpdateAvailability
import com.jeiel85.caduceus.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** What one "is there a newer version on Google Play?" check found. */
sealed interface StoreResult {
  data class Available(val versionCode: Int) : StoreResult
  data object UpToDate : StoreResult

  /** Play can't answer for this copy: not installed from Play (sideloaded/debug), or no Play Store. */
  data object NotFromPlay : StoreResult

  /** Play didn't answer (timeout, Play Store busy or offline). */
  data object Failed : StoreResult
}

/** The Play build's update rules, free of Play calls so tests can pin them (docs/DECISIONS.md D-014). */
object StoreUpdatePolicy {
  /** Coming back to the app re-asks Play only after this long; Play refreshes from Google on its own schedule. */
  val RECHECK_MILLIS: Long = TimeUnit.HOURS.toMillis(6)

  fun isStale(lastCheckedAt: Long, now: Long): Boolean =
    lastCheckedAt <= 0L || lastCheckedAt > now || now - lastCheckedAt >= RECHECK_MILLIS

  /** Offered only when Play has a strictly higher versionCode (a local build may be newer than the store's). */
  fun interpret(updateAvailability: Int, availableVersionCode: Int, installedVersionCode: Int): StoreResult =
    if (updateAvailability == UpdateAvailability.UPDATE_AVAILABLE && availableVersionCode > installedVersionCode) {
      StoreResult.Available(availableVersionCode)
    } else {
      StoreResult.UpToDate
    }

  /**
   * Whether a posted "new version" notice may be cleared: only on a definite answer that nothing newer
   * is offered ([result] null = no new check because the last definite one is fresh). A failed check
   * clears nothing — the notice's version stays recorded as notified and would not be posted again.
   */
  fun clearsNotice(result: StoreResult?, available: Int?): Boolean = when (result) {
    StoreResult.UpToDate, StoreResult.NotFromPlay -> true
    null -> available == null
    is StoreResult.Available, StoreResult.Failed -> false
  }

  /** One notification per version: the background check runs twice a day. */
  fun shouldNotify(availableVersionCode: Int, notifiedVersionCode: Int): Boolean = availableVersionCode != notifiedVersionCode
}

/**
 * The Play build asks the Google Play app on this phone (Play In-App Updates API), which knows every
 * track open to this user, closed testing included. The answer drives a banner, the Settings row and
 * one notification per version, all leading to the Play listing; Play does the installing — this
 * build never downloads or installs anything (same approach as Homebase and AI Usage).
 */
object StoreUpdates {
  private const val TAG = "StoreUpdates"
  private const val TIMEOUT_MILLIS = 15_000L

  private val _available = MutableStateFlow<Int?>(null)

  /** The newer versionCode Play offers, or null. */
  val available: StateFlow<Int?> = _available.asStateFlow()

  @Volatile private var lastCheckedAt = 0L

  /** Debug builds only ([useFakeUpdate]): the versionCode to pretend Play offers, or 0. */
  @Volatile private var fakeVersionCode = 0

  /** One bounded call to the Play Store app; only a definite answer clears [available]. Any thread. */
  suspend fun check(context: Context): StoreResult {
    val result = withTimeoutOrNull(TIMEOUT_MILLIS) { query(context.applicationContext) } ?: StoreResult.Failed
    when (result) {
      is StoreResult.Available -> _available.value = result.versionCode
      StoreResult.UpToDate, StoreResult.NotFromPlay -> _available.value = null
      StoreResult.Failed -> Unit
    }
    if (result != StoreResult.Failed) lastCheckedAt = System.currentTimeMillis()
    return result
  }

  /** The new answer, or null when the last definite one is fresh enough and Play was not asked. */
  suspend fun checkIfStale(context: Context): StoreResult? =
    if (StoreUpdatePolicy.isStale(lastCheckedAt, System.currentTimeMillis())) check(context) else null

  private suspend fun query(context: Context): StoreResult = try {
    val info = manager(context).requestInfo()
    StoreUpdatePolicy.interpret(info.updateAvailability(), info.availableVersionCode(), BuildConfig.VERSION_CODE)
  } catch (e: InstallException) {
    Log.i(TAG, "Play can't check this copy: ${e.errorCode}")
    if (e.errorCode in NOT_FROM_PLAY) StoreResult.NotFromPlay else StoreResult.Failed
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    Log.w(TAG, "update check failed", e)
    StoreResult.Failed
  }

  private val NOT_FROM_PLAY = setOf(
    InstallErrorCode.ERROR_APP_NOT_OWNED,
    InstallErrorCode.ERROR_API_NOT_AVAILABLE,
    InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND,
  )

  private fun manager(context: Context): AppUpdateManager =
    if (BuildConfig.DEBUG && fakeVersionCode > 0) FakeAppUpdateManager(context).apply { setUpdateAvailable(fakeVersionCode) }
    else AppUpdateManagerFactory.create(context)

  private suspend fun AppUpdateManager.requestInfo(): AppUpdateInfo = suspendCancellableCoroutine { cont ->
    appUpdateInfo
      .addOnSuccessListener { cont.resume(it) }
      .addOnFailureListener { cont.resumeWith(Result.failure(it)) }
  }

  /**
   * Debug builds only: `adb shell am start -n com.jeiel85.caduceus.debug/com.jeiel85.caduceus.MainActivity
   * --ei caduceus.fakeStoreUpdate 99` pretends Play offers that versionCode (the real API answers only
   * for a copy installed from Play). Lasts for this process.
   */
  fun useFakeUpdate(versionCode: Int) {
    if (!BuildConfig.DEBUG) return
    fakeVersionCode = versionCode
    lastCheckedAt = 0L
  }

  const val EXTRA_FAKE_UPDATE = "caduceus.fakeStoreUpdate"

  /** The Play Store app's page for this app, or the web listing without one. Testers see their track's version there. */
  fun openStore(context: Context) {
    try {
      context.startActivity(storeIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
      runCatching {
        context.startActivity(
          Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      }
    }
  }

  fun storeIntent(context: Context): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")).setPackage("com.android.vending")
}
