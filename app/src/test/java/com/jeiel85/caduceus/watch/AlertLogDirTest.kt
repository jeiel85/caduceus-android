package com.jeiel85.caduceus.watch

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** D-030: the server alert log folder has a default until the user saves one (empty = off). */
@RunWith(RobolectricTestRunner::class)
class AlertLogDirTest {
  private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("alert_dir_test", Context.MODE_PRIVATE)
    .also { it.edit().clear().commit() }

  @Test fun neverSetUsesTheDefault() {
    assertEquals("/opt/alerts", WatchPrefs.alertLogDir(prefs))
  }

  @Test fun savedEmptyTurnsItOff() {
    prefs.edit().putString("watch_alert_dir", "  ").commit()
    assertNull(WatchPrefs.alertLogDir(prefs))
  }

  @Test fun savedFolderWins() {
    prefs.edit().putString("watch_alert_dir", " /srv/alerts ").commit()
    assertEquals("/srv/alerts", WatchPrefs.alertLogDir(prefs))
  }
}
