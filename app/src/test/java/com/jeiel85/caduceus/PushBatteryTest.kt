package com.jeiel85.caduceus

import com.jeiel85.caduceus.push.PushBattery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PushBatteryTest {
  private val week = PushBattery.REMIND_EVERY_MS
  private val now = 1_800_000_000_000L

  @Test fun nothingHeldBackNeverReminds() {
    assertFalse(PushBattery.due(limited = false, lastRemindedMs = 0L, nowMs = now))
  }

  @Test fun firstTimeRemindsAtOnce() {
    assertTrue(PushBattery.due(limited = true, lastRemindedMs = 0L, nowMs = now))
  }

  @Test fun remindsAgainOnlyAfterAWeek() {
    assertFalse(PushBattery.due(true, now - week + 60_000, now))
    assertTrue(PushBattery.due(true, now - week, now))
  }

  @Test fun clockMovedBackRemindsInsteadOfWaitingYears() {
    assertTrue(PushBattery.due(true, now + week, now))
  }
}
