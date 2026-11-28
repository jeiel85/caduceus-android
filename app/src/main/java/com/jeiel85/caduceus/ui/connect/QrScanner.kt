package com.jeiel85.caduceus.ui.connect

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google's code scanner. Its UI is a Play services module fetched on first use, and the first
 * download often fails while Play services keeps retrying in the background (seen on a Play
 * emulator: failed after ~60 s, installed ~60 s later). So a failed install is not final: we keep
 * checking until the module is there or [MODULE_WAIT_MS] passes. Only when the download cannot
 * happen at all (no Play services, no Play Store to fetch through) do we give up at once.
 */
internal object QrScanner {
  sealed interface Result {
    data class Code(val raw: String) : Result
    data object Cancelled : Result
    /** [reason] is a short code shown to the user so a tester report says why (see [failureReason]). */
    data class Unavailable(val reason: String) : Result {
      /** True when this device can never get the scanner, so "try again" would not help. */
      val permanent get() = reason == REASON_NO_PLAY_STORE || reason.startsWith(REASON_PLAY_SERVICES)
    }
    /**
     * The scanner opened but returned no code. Play services 26.45 reports Back as an error
     * (MlKitException 13, "Failed to scan code.") rather than a cancel, so this must not claim the
     * scanner is unavailable.
     */
    data class NotRead(val reason: String) : Result
  }

  const val MODULE_WAIT_MS = 180_000L
  private const val POLL_MS = 3_000L
  private const val TAG = "CaduceusQr"
  private const val PLAY_STORE = "com.android.vending"

  suspend fun scan(context: Context, onPreparing: () -> Unit): Result {
    // The scanner runs inside Play services, so without them nothing can work.
    playServicesProblem(context)?.let { Log.w(TAG, "scanner needs Play services: $it"); return Result.Unavailable(it) }
    val scanner = GmsBarcodeScanning.getClient(
      context,
      GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
    )
    val installer = ModuleInstall.getClient(context)
    try {
      suspend fun available() = installer.areModulesAvailable(scanner).awaitOutcome()?.areModulesAvailable() == true
      if (!available()) {
        // Only a download goes through the Play Store; an already installed module opens without it.
        if (!playStoreEnabled(context)) {
          Log.w(TAG, "scanner module missing and no Play Store to fetch it")
          return Result.Unavailable(REASON_NO_PLAY_STORE)
        }
        onPreparing()
        // Progress is read by polling: the install listener reports a retried download as failed
        // and is not called at all when the module is already installed. A failed request is not
        // taken as final either, since Play services retries on its own; the checks above cover
        // the cases where it never can.
        installer.installModules(ModuleInstallRequest.newBuilder().addApi(scanner).build())
          .addOnFailureListener { Log.w(TAG, "scanner module install request failed", it) }
        if (!pollUntil(MODULE_WAIT_MS, POLL_MS) { available() }) {
          Log.w(TAG, "scanner module still missing after ${MODULE_WAIT_MS / 1000} s")
          return Result.Unavailable(REASON_TIMEOUT)
        }
      }
      val code = try {
        scanner.startScan().awaitOutcome() ?: return Result.Cancelled
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(TAG, "scanner closed without a code", e)
        return Result.NotRead(failureReason(e))
      }
      return Result.Code(code.rawValue.orEmpty())
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(TAG, "scanner unavailable", e)
      return Result.Unavailable(failureReason(e))
    }
  }

  /** The reason code when Play services are missing, disabled or too old, else null. */
  private fun playServicesProblem(context: Context): String? {
    val gms = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
    return if (gms == ConnectionResult.SUCCESS) null else "$REASON_PLAY_SERVICES$gms"
  }

  /** Module downloads go through the Play Store (seen in logcat: Play services binds to it). */
  private fun playStoreEnabled(context: Context): Boolean = try {
    context.packageManager.getApplicationInfo(PLAY_STORE, 0).enabled
  } catch (_: PackageManager.NameNotFoundException) {
    false
  }
}

internal const val REASON_TIMEOUT = "timeout"
internal const val REASON_NO_PLAY_STORE = "no-play-store"
internal const val REASON_PLAY_SERVICES = "play-services-"

/** Short, non-identifying code for a scanner failure: the API status or ML Kit error code. */
internal fun failureReason(e: Throwable): String = when (e) {
  is ApiException -> "api-${e.statusCode}"
  is MlKitException -> "mlkit-${e.errorCode}"
  else -> e.javaClass.simpleName.ifEmpty { "error" }
}

/** Calls [check] every [intervalMs] until it returns true (→ true) or [timeoutMs] passes (→ false). */
internal suspend fun pollUntil(timeoutMs: Long, intervalMs: Long, check: suspend () -> Boolean): Boolean {
  var waited = 0L
  while (true) {
    if (check()) return true
    if (waited >= timeoutMs) return false
    delay(intervalMs)
    waited += intervalMs
  }
}

/** Awaits a Play services task; a task cancelled on its side (scanner closed with Back) gives null. */
private suspend fun <T> Task<T>.awaitOutcome(): T? = suspendCancellableCoroutine { c ->
  addOnCompleteListener { t ->
    when {
      t.isCanceled -> c.resume(null)
      t.isSuccessful -> c.resume(t.result)
      else -> c.resumeWithException(t.exception ?: IllegalStateException("Play services task failed"))
    }
  }
}
