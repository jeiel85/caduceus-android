package com.jeiel85.caduceus

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Status
import com.google.mlkit.common.MlKitException
import com.jeiel85.caduceus.ui.connect.QrScanner
import com.jeiel85.caduceus.ui.connect.REASON_NO_PLAY_STORE
import com.jeiel85.caduceus.ui.connect.REASON_TIMEOUT
import com.jeiel85.caduceus.ui.connect.failureReason
import com.jeiel85.caduceus.ui.connect.pollUntil
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QrScannerTest {
  @Test fun returnsAtOnceWhenAlreadyThere() = runTest {
    var calls = 0
    assertTrue(pollUntil(10_000, 1_000) { calls++; true })
    assertEquals(1, calls)
    assertEquals(0, currentTime)
  }

  // Play services fails its first download and retries; the module shows up later.
  @Test fun keepsWaitingPastAnEarlyMissUntilTheModuleArrives() = runTest {
    var calls = 0
    assertTrue(pollUntil(QrScanner.MODULE_WAIT_MS, 3_000) { ++calls >= 40 })
    assertEquals(40, calls)
    assertEquals(39 * 3_000L, currentTime)
  }

  @Test fun givesUpAfterTheTimeout() = runTest {
    var calls = 0
    assertFalse(pollUntil(9_000, 3_000) { calls++; false })
    assertEquals(4, calls) // at 0, 3, 6 and 9 s
    assertEquals(9_000L, currentTime)
  }

  // The code ends up in the message testers send us, so it must say where it failed.
  @Test fun failureReasonNamesTheSource() {
    assertEquals("api-17", failureReason(ApiException(Status(17))))
    assertEquals("mlkit-14", failureReason(MlKitException("waiting", MlKitException.UNAVAILABLE)))
    assertEquals("IllegalStateException", failureReason(IllegalStateException("x")))
  }

  @Test fun onlyDeviceLevelBlockersArePermanent() {
    assertTrue(QrScanner.Result.Unavailable(REASON_NO_PLAY_STORE).permanent)
    assertTrue(QrScanner.Result.Unavailable("play-services-1").permanent)
    assertFalse(QrScanner.Result.Unavailable(REASON_TIMEOUT).permanent)
    assertFalse(QrScanner.Result.Unavailable("api-17").permanent)
  }
}
