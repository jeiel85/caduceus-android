package com.jeiel85.caduceus.ui.connect

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs the QR scan outside the Connect screen's composition, so rotating while the scanner module
 * downloads or the scanner is open does not lose the wait or the scanned code (the same reason the
 * route lives in NavViewModel). The screen cancels it when it is really left.
 */
internal class ConnectScanViewModel(app: Application) : AndroidViewModel(app) {
  private val _waiting = MutableStateFlow(false)
  /** True while the scanner module is being fetched (the scanner itself is not open yet). */
  val waiting: StateFlow<Boolean> = _waiting.asStateFlow()

  private val _result = MutableStateFlow<QrScanner.Result?>(null)
  /** The last scan outcome, kept until the screen [consume]s it. */
  val result: StateFlow<QrScanner.Result?> = _result.asStateFlow()

  private var job: Job? = null

  fun scan() {
    if (job?.isActive == true) return
    _result.value = null
    job = viewModelScope.launch {
      try {
        _result.value = QrScanner.scan(getApplication()) { _waiting.value = true }
      } finally {
        _waiting.value = false
      }
    }
  }

  fun cancel() {
    job?.cancel()
    _waiting.value = false
  }

  fun consume() { _result.value = null }
}
