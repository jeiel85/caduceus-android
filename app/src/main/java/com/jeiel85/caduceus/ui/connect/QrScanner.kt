package com.jeiel85.caduceus.ui.connect

import android.content.Context
import android.util.Log
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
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
 * checking until the module is there or [MODULE_WAIT_MS] passes.
 */
internal object QrScanner {
  sealed interface Result {
    data class Code(val raw: String) : Result
    data object Cancelled : Result
    data object Unavailable : Result
  }

  const val MODULE_WAIT_MS = 180_000L
  private const val POLL_MS = 3_000L
  private const val TAG = "CaduceusQr"

  suspend fun scan(context: Context, onPreparing: () -> Unit): Result {
    val scanner = GmsBarcodeScanning.getClient(
      context,
      GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
    )
    val installer = ModuleInstall.getClient(context)
    try {
      suspend fun available() = installer.areModulesAvailable(scanner).awaitOutcome()?.areModulesAvailable() == true
      if (!available()) {
        onPreparing()
        // Only asks Play services to fetch it; progress is read by polling below because the
        // install listener reports a retried download as failed and is skipped when already installed.
        installer.installModules(ModuleInstallRequest.newBuilder().addApi(scanner).build())
          .addOnFailureListener { Log.w(TAG, "scanner module install request failed", it) }
        if (!pollUntil(MODULE_WAIT_MS, POLL_MS) { available() }) {
          Log.w(TAG, "scanner module still missing after ${MODULE_WAIT_MS / 1000} s")
          return Result.Unavailable
        }
      }
      return when (val code = scanner.startScan().awaitOutcome()) {
        null -> Result.Cancelled
        else -> Result.Code(code.rawValue.orEmpty())
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(TAG, "scanner unavailable", e)
      return Result.Unavailable
    }
  }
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
