package com.jeiel85.caduceus.update

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * `update.json`, attached by the release workflow to every GitHub Release
 * (`tools/update_manifest.py`):
 *
 * ```json
 * {"versionCode": 5, "versionName": "0.2.1", "apk": "caduceus-v0.2.1.apk", "sha256": "<64 hex>", "size": 4695364}
 * ```
 *
 * The APK URL is built here from the repository, the tag (`v` + versionName) and the file name,
 * never taken from the file, so a changed manifest can only point at this repository's own
 * release asset. Anything that does not look exactly like that is rejected (null). Installed apps
 * read this format: it is a public contract (docs/DECISIONS.md D-012).
 */
data class UpdateManifest(
  val versionCode: Int,
  val versionName: String,
  val apkName: String,
  val sha256: String,
  val sizeBytes: Long,
) {
  fun apkUrl(repo: String): String = "https://github.com/$repo/releases/download/v$versionName/$apkName"

  companion object {
    /** Stable address of the newest release's manifest; GitHub redirects it to the asset. */
    fun latestUrl(repo: String): String = "https://github.com/$repo/releases/latest/download/update.json"

    const val MAX_APK_BYTES = 100L * 1024 * 1024
    const val MAX_MANIFEST_BYTES = 16 * 1024

    private val VERSION_NAME = Regex("""\d{1,3}\.\d{1,3}\.\d{1,3}""")
    private val APK_NAME = Regex("""[A-Za-z0-9._-]{1,80}\.apk""")
    private val SHA256 = Regex("""[0-9a-f]{64}""")

    fun parse(json: String): UpdateManifest? = try {
      val o = JSONObject(json)
      UpdateManifest(
        versionCode = o.getInt("versionCode"),
        versionName = o.getString("versionName"),
        apkName = o.getString("apk"),
        sha256 = o.getString("sha256").lowercase(),
        sizeBytes = o.getLong("size"),
      ).takeIf {
        it.versionCode > 0 && VERSION_NAME.matches(it.versionName) &&
          APK_NAME.matches(it.apkName) && !it.apkName.startsWith(".") &&
          SHA256.matches(it.sha256) && it.sizeBytes in 1..MAX_APK_BYTES
      }
    } catch (_: Exception) {
      null
    }
  }
}

/** What Settings knows about a newer GitHub release. Reasons are string resources. */
sealed interface UpdateStatus {
  data object Unknown : UpdateStatus
  data object Checking : UpdateStatus
  data object UpToDate : UpdateStatus
  data class CheckFailed(val reason: Int) : UpdateStatus
  data class Available(val versionName: String, val versionCode: Int) : UpdateStatus
  /** [progress] is 0..1. */
  data class Downloading(val versionName: String, val progress: Float) : UpdateStatus
  /** Downloaded and verified; waiting for "Install" (e.g. after allowing this source). */
  data class ReadyToInstall(val versionName: String) : UpdateStatus
  /** Handed to Android's installer; on success Android replaces the app. */
  data class Installing(val versionName: String) : UpdateStatus
  data class Failed(val versionName: String, val reason: Int) : UpdateStatus
}

val UpdateStatus.offersUpdate: Boolean
  get() = this is UpdateStatus.Available || this is UpdateStatus.Downloading || this is UpdateStatus.ReadyToInstall ||
    this is UpdateStatus.Installing || this is UpdateStatus.Failed

/** When to check and when the app may install without asking. Pure, so `UpdatePolicyTest` pins it. */
object UpdatePolicy {
  /** Coming back to the app re-checks only after this long; "Check for updates" always checks. */
  val RECHECK_MILLIS: Long = TimeUnit.HOURS.toMillis(6)

  /** `PackageInstaller.SessionParams.setRequireUserAction` exists from Android 12. */
  const val SILENT_INSTALL_MIN_SDK = 31

  /** A version whose silent install failed this often is left to the user (notification + banner). */
  const val MAX_SILENT_ATTEMPTS = 2

  fun isStale(lastCheckedAt: Long, now: Long): Boolean =
    lastCheckedAt <= 0L || lastCheckedAt > now || now - lastCheckedAt >= RECHECK_MILLIS

  /**
   * Install in the background without a confirmation only when the user allows it, Android can,
   * the app is not on screen (replacing it would close a chat under their fingers), this install
   * is signed with the GitHub key, and this version has not already asked for a confirmation or
   * failed too often.
   */
  fun shouldInstallSilently(
    autoInstall: Boolean, deviceSdk: Int, appVisible: Boolean, signerMatches: Boolean, canRequestInstalls: Boolean,
    offeredVersionCode: Int, needsConfirmVersionCode: Int, failedVersionCode: Int, failedAttempts: Int,
  ): Boolean =
    autoInstall && deviceSdk >= SILENT_INSTALL_MIN_SDK && !appVisible && signerMatches && canRequestInstalls &&
      offeredVersionCode != needsConfirmVersionCode &&
      !(offeredVersionCode == failedVersionCode && failedAttempts >= MAX_SILENT_ATTEMPTS)

  /** One "new version" notification per version, only for something newer than this install. */
  fun shouldNotify(backgroundCheck: Boolean, offeredVersionCode: Int, installedVersionCode: Int, notifiedVersionCode: Int): Boolean =
    backgroundCheck && offeredVersionCode > installedVersionCode && offeredVersionCode != notifiedVersionCode
}

/** The GitHub updater's settings and bookkeeping. */
class UpdatePrefs(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("github_update", Context.MODE_PRIVATE)

  /** Check GitHub every 12 hours even when the app is closed, and notify. */
  var backgroundCheck: Boolean
    get() = prefs.getBoolean("background_check", true)
    set(value) = prefs.edit().putBoolean("background_check", value).apply()

  /** Install while the app is not in use (Android 12+). */
  var autoInstall: Boolean
    get() = prefs.getBoolean("auto_install", true)
    set(value) = prefs.edit().putBoolean("auto_install", value).apply()

  var notifiedVersionCode: Int
    get() = prefs.getInt("notified", 0)
    set(value) = prefs.edit().putInt("notified", value).apply()

  /** The home banner was closed for this version; a later version shows it again. */
  var dismissedVersionCode: Int
    get() = prefs.getInt("dismissed", 0)
    set(value) = prefs.edit().putInt("dismissed", value).apply()

  /** Android asked to confirm this version's silent install: leave it to the user. */
  var needsConfirmVersionCode: Int
    get() = prefs.getInt("needs_confirm", 0)
    set(value) = prefs.edit().putInt("needs_confirm", value).apply()

  val failedVersionCode: Int get() = prefs.getInt("failed_version", 0)
  val failedAttempts: Int get() = prefs.getInt("failed_attempts", 0)

  fun addSilentFailure(versionCode: Int) {
    val attempts = if (failedVersionCode == versionCode) failedAttempts + 1 else 1
    prefs.edit().putInt("failed_version", versionCode).putInt("failed_attempts", attempts).apply()
  }

  /** The versionCode handed to Android's installer, so the next process can tell it was replaced. 0 = none. */
  var installingVersionCode: Int
    get() = prefs.getInt("installing", 0)
    // commit(), not apply(): Android may kill this process right after the install starts.
    @SuppressLint("ApplySharedPref")
    set(value) { prefs.edit().putInt("installing", value).commit() }
}
