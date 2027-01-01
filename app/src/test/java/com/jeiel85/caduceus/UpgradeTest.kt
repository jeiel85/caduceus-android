package com.jeiel85.caduceus

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jeiel85.caduceus.data.model.AuthKind
import com.jeiel85.caduceus.data.model.ServerConfig
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import com.jeiel85.caduceus.data.model.Tokens
import com.jeiel85.caduceus.data.store.BotNames
import com.jeiel85.caduceus.data.store.Secret
import com.jeiel85.caduceus.data.store.SecretBox
import com.jeiel85.caduceus.data.store.ServerStore
import com.jeiel85.caduceus.ui.MainViewModel
import com.jeiel85.caduceus.ui.notify.AlertHistory
import com.jeiel85.caduceus.ui.theme.ThemeMode
import com.jeiel85.caduceus.watch.WatchPrefs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What v0.19.1 left on the phone is read by this version: `upgrade/prefs-0.19.1.json` was written by
 * v0.19.1's own code (its sealing replaced, since the Keystore key never leaves a phone).
 */
@RunWith(RobolectricTestRunner::class)
class UpgradeTest {
  private val app = ApplicationProvider.getApplicationContext<Application>()
  private fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
  private object PlainBox : SecretBox { override fun seal(plain: String) = "p:$plain"; override fun open(sealed: String) = sealed.removePrefix("p:") }

  @Before fun putBack() {
    val saved = JSONObject(javaClass.getResource("/upgrade/prefs-0.19.1.json")!!.readText())
    saved.keys().forEach { file ->
      val e = prefs(file).edit().clear(); val o = saved.getJSONObject(file)
      o.keys().forEach { k -> val v = o.getJSONObject(k); when (v.getString("type")) { "String" -> e.putString(k, v.getString("value")); "Boolean" -> e.putBoolean(k, v.getBoolean("value")); "Long" -> e.putLong(k, v.getLong("value")); else -> error(k) } }
      e.commit()
    }
  }

  @Test fun serversAndTheirSecretsCarryOver() {
    val s = ServerStore(prefs("caduceus"), PlainBox)
    assertEquals(
      listOf(
        ServerConfig(id = "home", name = "Home", baseUrl = "https://home.example.ts.net:9443", username = "demo"),
        ServerConfig(id = "office", name = "Office", baseUrl = "", username = "", auth = AuthKind.TOKEN, ssh = SshConfig("office.example.net", 2222, "me", SshAuth.PRIVATE_KEY, "127.0.0.1", 9119, "SHA256:abc")),
      ),
      s.servers.value,
    )
    assertEquals("office", s.activeServerId)
    assertEquals("pass-1", s.secret("home", Secret.DASHBOARD_PASSWORD)); assertEquals(Tokens("acc", "ref", 1767225600, "basic"), s.tokens("home")); assertEquals(mapOf("X-Access" to "k"), s.extraHeaders("home"))
    assertEquals(listOf("tok", "key", "phrase"), listOf(Secret.SESSION_TOKEN, Secret.SSH_PRIVATE_KEY, Secret.SSH_KEY_PASSPHRASE).map { s.secret("office", it) })
  }

  @Test fun settingsNotificationsAndTheLockCarryOver() {
    val c = AppContainer(app)
    assertTrue("the app lock stays on", c.appLock.enabled); assertTrue("and the app opens locked", c.appLock.locked.value)
    assertEquals("ko", AppLocale.get(app)); assertEquals("LIGHT", c.settings.getString("theme", null))
    assertFalse("cron alerts stay off", WatchPrefs.cronAlerts(app))
    // Read at the time it was written: the list keeps 30 days.
    val alerts = AlertHistory(prefs("alert_history")) { 1767225600000 }.entries.value
    assertEquals(listOf("a2", "a1"), alerts.map { it.id }); assertEquals("The disk is full", alerts[1].body); assertTrue(alerts[0].failed)
    assertEquals("Butler", BotNames(prefs("bot_names")).label("home", "default"))
    assertEquals(ThemeMode.LIGHT, MainViewModel(app).theme.value)
  }
}
