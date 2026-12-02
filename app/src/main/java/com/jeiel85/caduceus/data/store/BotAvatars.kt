package com.jeiel85.caduceus.data.store

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * The last known picture of each bot, per server, as small PNG files in the app's private storage, so
 * a notification raised in the background shows the bot's face as Telegram does without asking the
 * server first. Written whenever the app reads or changes the pictures (DashboardViewModel); kept only
 * on this phone.
 */
class BotAvatars(private val dir: File) {
  /** Stores [picture] as [profile]'s, or removes the stored one when [picture] is null. */
  @Synchronized fun put(serverId: String, profile: String, picture: Bitmap?) {
    val f = file(serverId, profile)
    if (picture == null) { f.delete(); return }
    val small = shrink(picture)
    runCatching {
      f.parentFile?.mkdirs()
      val tmp = File(f.parentFile, f.name + ".tmp")
      tmp.outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
      if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
    if (small !== picture) small.recycle()
  }

  /** [profile]'s stored picture, or null when there is none or it cannot be read. */
  fun get(serverId: String, profile: String): Bitmap? {
    val f = file(serverId, profile)
    if (!f.isFile) return null
    return runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull()
  }

  /** Forgets every picture of [serverId]. */
  @Synchronized fun forget(serverId: String) {
    File(dir, key(serverId)).deleteRecursively()
  }

  /** Drops the pictures of [serverId]'s bots that are not in [profiles] (deleted on the server). */
  @Synchronized fun keepOnly(serverId: String, profiles: Set<String>) {
    val names = profiles.mapTo(HashSet()) { key(it) + ".png" }
    File(dir, key(serverId)).listFiles()?.forEach { if (it.name.endsWith(".png") && it.name !in names) it.delete() }
  }

  private fun file(serverId: String, profile: String) = File(File(dir, key(serverId)), key(profile) + ".png")

  private companion object {
    /** A notification icon is at most 48 dp; 192 px covers xxxhdpi. */
    const val EDGE = 192

    /** Server ids and profile names as safe file names: their UTF-8 bytes in hex. */
    fun key(s: String) = s.toByteArray().joinToString("") { "%02x".format(it) }.ifEmpty { "_" }

    fun shrink(b: Bitmap): Bitmap {
      val long = maxOf(b.width, b.height)
      if (long <= EDGE) return b
      val scale = EDGE.toFloat() / long
      return Bitmap.createScaledBitmap(b, maxOf(1, (b.width * scale).toInt()), maxOf(1, (b.height * scale).toInt()), true)
    }
  }
}
