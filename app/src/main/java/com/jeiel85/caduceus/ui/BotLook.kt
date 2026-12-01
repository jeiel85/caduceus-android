package com.jeiel85.caduceus.ui

/** How a bot without a picture is drawn, the same in the app (BotAvatar) and in its notifications. */
object BotLook {
  private val PALETTE = longArrayOf(0xFF5B6CC9, 0xFF2E8B7A, 0xFFC9624B, 0xFF3F7CB8, 0xFF8A5CB8, 0xFFB8863F)

  /** [profile]'s own colour (ARGB). */
  fun color(profile: String): Int = PALETTE[Math.floorMod(profile.hashCode(), PALETTE.size)].toInt()

  /** The first letter of [label], upper-cased; "?" for an empty name. */
  fun initial(label: String): String {
    val t = label.trim()
    if (t.isEmpty()) return "?"
    return String(Character.toChars(t.codePointAt(0))).uppercase()
  }
}
