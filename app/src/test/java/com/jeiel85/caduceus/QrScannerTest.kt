package com.jeiel85.caduceus

import com.jeiel85.caduceus.ui.connect.QrScanner
import com.jeiel85.caduceus.ui.connect.pollUntil
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
