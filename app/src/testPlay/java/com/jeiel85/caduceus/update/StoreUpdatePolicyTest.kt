package com.jeiel85.caduceus.update

import com.google.android.play.core.install.model.UpdateAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Play build's "new version on Google Play" rules (docs/DECISIONS.md D-014). */
class StoreUpdatePolicyTest {
  @Test fun offeredOnlyWhenPlayHasAHigherVersion() {
    assertEquals(StoreResult.Available(9), StoreUpdatePolicy.interpret(UpdateAvailability.UPDATE_AVAILABLE, 9, 8))
    assertEquals("a local build newer than the store's", StoreResult.UpToDate, StoreUpdatePolicy.interpret(UpdateAvailability.UPDATE_AVAILABLE, 8, 9))
    assertEquals(StoreResult.UpToDate, StoreUpdatePolicy.interpret(UpdateAvailability.UPDATE_NOT_AVAILABLE, 0, 8))
    assertEquals("Play is already installing it", StoreResult.UpToDate, StoreUpdatePolicy.interpret(UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS, 9, 8))
  }

  @Test fun onlyADefiniteAnswerClearsTheNotice() {
    assertFalse("a failed check after a restart keeps the notice", StoreUpdatePolicy.clearsNotice(StoreResult.Failed, null))
    assertFalse(StoreUpdatePolicy.clearsNotice(StoreResult.Available(9), 9))
    assertTrue(StoreUpdatePolicy.clearsNotice(StoreResult.UpToDate, null))
    assertTrue(StoreUpdatePolicy.clearsNotice(StoreResult.NotFromPlay, null))
    assertTrue("fresh definite answer: nothing newer", StoreUpdatePolicy.clearsNotice(null, null))
    assertFalse(StoreUpdatePolicy.clearsNotice(null, 9))
  }

  @Test fun recheckAndNotifyOncePerVersion() {
    val h = StoreUpdatePolicy.RECHECK_MILLIS
    assertTrue(StoreUpdatePolicy.isStale(0, 1_000))
    assertFalse(StoreUpdatePolicy.isStale(1_000, 1_000 + h - 1))
    assertTrue(StoreUpdatePolicy.isStale(1_000, 1_000 + h))
    assertTrue("clock set back", StoreUpdatePolicy.isStale(5_000, 1_000))
    assertTrue(StoreUpdatePolicy.shouldNotify(9, 0))
    assertFalse(StoreUpdatePolicy.shouldNotify(9, 9))
    assertTrue(StoreUpdatePolicy.shouldNotify(10, 9))
  }
}
