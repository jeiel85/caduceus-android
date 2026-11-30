package com.jeiel85.caduceus.data.store

import android.content.SharedPreferences
import com.jeiel85.caduceus.data.model.Profile
import org.json.JSONObject

/**
 * The last known bot name of each profile, per server ([Profile.label]), so a notification raised
 * in the background says "뵈뵈 · 메일" without asking the server first. Refreshed whenever the
 * profile list is read; kept only on this phone.
 */
class BotNames(private val prefs: SharedPreferences) {
  @Synchronized fun put(serverId: String, profiles: List<Profile>) {
    if (profiles.isEmpty()) return
    val o = JSONObject()
    profiles.forEach { o.put(it.name, it.label) }
    prefs.edit().putString(serverId, o.toString()).apply()
  }

  /** The bot's name, else the profile id; "" for no profile. */
  fun label(serverId: String, profile: String?): String {
    if (profile.isNullOrEmpty()) return ""
    val raw = prefs.getString(serverId, null) ?: return profile
    return runCatching { JSONObject(raw).optString(profile) }.getOrNull()?.ifEmpty { null } ?: profile
  }

  fun forget(serverId: String) = prefs.edit().remove(serverId).apply()
}
