package com.jeiel85.caduceus

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * In-app language override ("" = follow the system). Applied by wrapping the Activity's base
 * context, so it works the same on every supported API level; Android 13+ also lists the app in
 * the system per-app language settings via res/xml/locales_config.xml.
 */
object AppLocale {
  private const val PREFS = "settings"
  private const val KEY = "lang"
  val supported = listOf("", "ko", "en")

  fun get(context: Context): String = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: ""

  fun set(context: Context, tag: String) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
  }

  fun wrap(base: Context): Context {
    val tag = get(base).ifEmpty { return base }
    val locale = Locale.forLanguageTag(tag)
    Locale.setDefault(locale)
    val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
    return base.createConfigurationContext(config)
  }
}
