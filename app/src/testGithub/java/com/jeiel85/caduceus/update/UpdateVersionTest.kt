package com.jeiel85.caduceus.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {
  @Test fun versionComparison() {
    assertTrue(isNewer("0.2.0", "0.1.9"))
    assertTrue(isNewer("1.0.0", "0.9"))
    assertTrue(isNewer("0.1.10", "0.1.9"))
    assertFalse(isNewer("0.1.0", "0.1.0"))
    assertFalse(isNewer("0.1.0", "0.2.0"))
  }
}
