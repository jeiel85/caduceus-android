package com.jeiel85.caduceus.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.jeiel85.caduceus.BuildConfig
import com.jeiel85.caduceus.R
import com.jeiel85.caduceus.container
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * GitHub build: updates itself from GitHub Releases, the same way the other sideloaded apps do
 * (BebeCup, Homebase, Markleaf). docs/DECISIONS.md D-012.
 *
 * 1. Check: GET `releases/latest/download/update.json` ([UpdateManifest]) when the app comes to the
 *    front (at most every 6 hours), from Settings, and every 12 hours in the background
 *    ([UpdateWorker]). Only the URL and standard headers go out.
 * 2. Download the APK into the cache and check its size and SHA-256 against the manifest, and that
 *    it is this app at that versionCode. Only an install signed with the GitHub key
 *    ([BuildConfig.UPDATE_SIGNER_SHA256]) is offered an in-place update; Android refuses others.
 * 3. Install through a [PackageInstaller] session. Once Caduceus has installed itself, Android 12+
 *    lets later updates go through without asking, so the background check installs while the app
 *    is not in use ([UpdatePolicy]). Otherwise Android shows its confirmation, or in the background
 *    a notification says a version is ready.
 */
object GithubUpdates {
  const val ACTION_INSTALL_STATUS = "com.jeiel85.caduceus.update.INSTALL_STATUS"
  const val EXTRA_VERSION_CODE = "versionCode"
  const val EXTRA_SILENT = "silent"

  private const val TAG = "GithubUpdates"
  private const val UPDATE_DIR = "updates"

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Unknown)
  val status: StateFlow<UpdateStatus> = _status.asStateFlow()

  private val _dismissed = MutableStateFlow(0)
  /** The versionCode whose banner the user closed, or 0. */
  val dismissed: StateFlow<Int> = _dismissed.asStateFlow()

  @Volatile private var lastCheckedAt = 0L
  @Volatile private var restored = false
  @Volatile private var offered: UpdateManifest? = null
  @Volatile private var downloadJob: Job? = null
  @Volatile private var readyFile: File? = null
  /** The versionCode [readyFile] was verified as; 0 when there is none. */
  @Volatile private var readyVersionCode = 0
  private val downloading = AtomicBoolean(false)
  /** Android's confirmation for a session the user started, kept so the banner can reopen it. */
  @Volatile private var pendingConfirm: Intent? = null
  @Volatile private var signerMatchesCache: Boolean? = null

  val offeredVersionCode: Int? get() = offered?.versionCode

  /** App in front: re-checks when the last answer is older than [UpdatePolicy.RECHECK_MILLIS]. */
  suspend fun checkIfStale(context: Context) {
    restore(context)
    if (!UpdatePolicy.isStale(lastCheckedAt, System.currentTimeMillis())) return
    check(context, userAsked = false)
  }

  /** Settings > Check for updates: always checks. */
  suspend fun checkNow(context: Context) {
    restore(context)
    check(context, userAsked = true)
  }

  fun dismiss(context: Context, versionCode: Int) {
    UpdatePrefs(context).dismissedVersionCode = versionCode
    _dismissed.value = versionCode
  }

  private fun restore(context: Context) {
    if (restored) return
    restored = true
    _dismissed.value = UpdatePrefs(context).dismissedVersionCode
  }

  private suspend fun check(context: Context, userAsked: Boolean) {
    if (busy()) return
    val before = _status.value
    if (userAsked) _status.value = UpdateStatus.Checking
    try {
      val manifest = withContext(Dispatchers.IO) { fetchManifest(context) }
      if (manifest == null) {
        // A verified APK still waiting keeps its "Install" offer rather than hiding behind "check failed".
        _status.value = if (userAsked && !before.offersUpdate) UpdateStatus.CheckFailed(R.string.upd_check_failed) else before
        return
      }
      accept(context, manifest)
    } catch (e: CancellationException) {
      // The screen that asked went away (during the fetch or while the answer is being recorded):
      // don't leave "Checking" behind, or busy() blocks every later check.
      if (_status.value == UpdateStatus.Checking) _status.value = before
      throw e
    }
  }

  /** Records a check's answer; true when [manifest] is newer than this install. */
  private suspend fun accept(context: Context, manifest: UpdateManifest): Boolean {
    lastCheckedAt = System.currentTimeMillis()
    // A newer release supersedes an APK verified earlier: drop it so it is downloaded fresh.
    if (readyFile != null && readyVersionCode != manifest.versionCode) dropReady()
    withContext(Dispatchers.IO) { cleanLeftovers(context) }
    return if (manifest.versionCode > BuildConfig.VERSION_CODE) {
      offered = manifest
      _status.value = if (readyApk(manifest) != null) UpdateStatus.ReadyToInstall(manifest.versionName)
      else UpdateStatus.Available(manifest.versionName, manifest.versionCode)
      true
    } else {
      offered = null
      _status.value = UpdateStatus.UpToDate
      false
    }
  }

  /** [UpdateWorker]: check, then install without asking when [UpdatePolicy] allows it, else notify once. */
  suspend fun backgroundCheck(context: Context, isStopped: () -> Boolean) {
    val app = context.applicationContext
    restore(app)
    if (busy()) return
    val manifest = withContext(Dispatchers.IO) { fetchManifest(app) } ?: return
    if (!accept(app, manifest)) return
    val prefs = UpdatePrefs(app)
    val trySilent = !isStopped() && UpdatePolicy.shouldInstallSilently(
      autoInstall = prefs.autoInstall, deviceSdk = Build.VERSION.SDK_INT, appVisible = app.container.foreground.value,
      signerMatches = signerMatches(app), canRequestInstalls = canRequestInstalls(app),
      offeredVersionCode = manifest.versionCode, needsConfirmVersionCode = prefs.needsConfirmVersionCode,
      failedVersionCode = prefs.failedVersionCode, failedAttempts = prefs.failedAttempts,
    )
    // An APK verified earlier (a failed silent install, or the app was opened mid-download) is reused.
    val file = if (trySilent) readyApk(manifest) ?: downloadAndVerify(app, manifest) ?: run { prefs.addSilentFailure(manifest.versionCode); null } else null
    if (file != null) {
      when {
        // The user opened the app, turned auto-install off, or the work was stopped while downloading.
        isStopped() || app.container.foreground.value || !prefs.autoInstall -> Unit
        commitSession(app, file, manifest, silent = true) -> return
        else -> prefs.addSilentFailure(manifest.versionCode)
      }
    }
    if (!isStopped()) notifyIfDue(app, manifest)
  }

  /**
   * An operation in flight (checking, downloading, installing). A verified APK that is merely waiting
   * does not count: checks must still find a newer release, and the background retries the install.
   */
  private fun busy(): Boolean = _status.value is UpdateStatus.Checking || downloading.get() ||
    downloadJob?.isActive == true || _status.value is UpdateStatus.Installing

  /** The verified APK for exactly [manifest], if it is still on disk. */
  private fun readyApk(manifest: UpdateManifest): File? =
    readyFile?.takeIf { readyVersionCode == manifest.versionCode && it.exists() }

  private fun dropReady() {
    readyFile?.delete()
    readyFile = null
    readyVersionCode = 0
  }

  /** "Update" / "Install": downloads and verifies the offered APK, then installs it. Survives leaving the screen. */
  fun startUpdate(context: Context) {
    val app = context.applicationContext
    when (_status.value) {
      is UpdateStatus.Installing -> {
        // Android's confirmation was hidden: show it again.
        pendingConfirm?.let { runCatching { context.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        return
      }
      is UpdateStatus.ReadyToInstall -> if (offered?.let(::readyApk) != null) { installByUser(context); return }
      else -> Unit
    }
    val manifest = offered ?: return
    if (!signerMatches(app)) {
      _status.value = UpdateStatus.Failed(manifest.versionName, R.string.upd_signer_mismatch)
      return
    }
    if (downloadJob?.isActive == true || downloading.get()) return
    downloadJob = scope.launch {
      downloadAndVerify(app, manifest) ?: return@launch
      withContext(Dispatchers.Main) { installByUser(app) }
    }
  }

  /** The verified file, or null with the reason in [status]. One download at a time. */
  private suspend fun downloadAndVerify(context: Context, manifest: UpdateManifest): File? {
    if (!downloading.compareAndSet(false, true)) return null
    try {
      _status.value = UpdateStatus.Downloading(manifest.versionName, 0f)
      val file = try {
        download(context, manifest)
      } catch (e: CancellationException) {
        _status.value = UpdateStatus.Available(manifest.versionName, manifest.versionCode)
        throw e
      } catch (e: Exception) {
        Log.w(TAG, "update download failed", e)
        val verify = e is IOException && e.message?.startsWith("verify:") == true
        _status.value = UpdateStatus.Failed(manifest.versionName, if (verify) R.string.upd_verify_failed else R.string.upd_download_failed)
        return null
      }
      val problem = withContext(Dispatchers.IO) { archiveProblem(context, file, manifest) }
      if (problem != null) {
        file.delete()
        _status.value = UpdateStatus.Failed(manifest.versionName, problem)
        return null
      }
      readyFile = file
      readyVersionCode = manifest.versionCode
      _status.value = UpdateStatus.ReadyToInstall(manifest.versionName)
      return file
    } finally {
      downloading.set(false)
    }
  }

  /** Android asks once to allow installs from Caduceus; until then that settings page opens, and "Install" continues. */
  private fun installByUser(context: Context) {
    val app = context.applicationContext
    val manifest = offered ?: return
    val file = readyApk(manifest) ?: run {
      _status.value = UpdateStatus.Available(manifest.versionName, manifest.versionCode)
      return
    }
    if (!canRequestInstalls(app)) {
      try {
        context.startActivity(
          Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return
      } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "no unknown-sources settings page; trying the installer anyway", e)
      }
    }
    scope.launch { commitSession(app, file, manifest, silent = false) }
  }

  /** Writes [apk] into an install session and commits it; the outcome arrives in [UpdateInstallReceiver]. */
  @SuppressLint("RequestInstallPackagesPolicy")
  private fun commitSession(context: Context, apk: File, manifest: UpdateManifest, silent: Boolean): Boolean {
    val installer = context.packageManager.packageInstaller
    // A session an earlier attempt left behind (e.g. a confirmation never answered).
    installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
      setAppPackageName(context.packageName)
      setSize(apk.length())
      setInstallReason(PackageManager.INSTALL_REASON_USER)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
      // Another installer then has to ask before replacing Caduceus.
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) setRequestUpdateOwnership(true)
    }
    var sessionId = -1
    return try {
      sessionId = installer.createSession(params)
      installer.openSession(sessionId).use { session ->
        session.openWrite("base.apk", 0, apk.length()).use { out ->
          apk.inputStream().use { it.copyTo(out) }
          session.fsync(out)
        }
        UpdatePrefs(context).installingVersionCode = manifest.versionCode
        _status.value = UpdateStatus.Installing(manifest.versionName)
        val result = PendingIntent.getBroadcast(
          context, sessionId,
          Intent(context, UpdateInstallReceiver::class.java).setAction(ACTION_INSTALL_STATUS)
            .putExtra(EXTRA_VERSION_CODE, manifest.versionCode).putExtra(EXTRA_SILENT, silent),
          // The installer fills in the result extras, so it must be mutable (explicit intent, not exported).
          PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0),
        )
        session.commit(result.intentSender)
      }
      true
    } catch (e: Exception) {
      Log.w(TAG, "install session failed to start", e)
      if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
      UpdatePrefs(context).installingVersionCode = 0
      _status.value = if (silent) UpdateStatus.ReadyToInstall(manifest.versionName) else UpdateStatus.Failed(manifest.versionName, R.string.upd_install_start_failed)
      false
    }
  }

  /** [UpdateInstallReceiver]: how a session ended. Success needs nothing: Android replaces the app. */
  internal fun onInstallStatus(context: Context, versionCode: Int, silent: Boolean, status: Int, sessionId: Int, confirm: Intent?, message: String?) {
    val app = context.applicationContext
    val prefs = UpdatePrefs(app)
    val manifest = offered?.takeIf { it.versionCode == versionCode }
    val name = manifest?.versionName ?: ""
    val waiting: UpdateStatus = if (readyFile?.exists() == true) UpdateStatus.ReadyToInstall(name) else UpdateStatus.Available(name, versionCode)
    when (status) {
      PackageInstaller.STATUS_SUCCESS -> Unit
      PackageInstaller.STATUS_PENDING_USER_ACTION -> {
        if (!silent && confirm != null) {
          pendingConfirm = confirm
          try {
            app.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
          } catch (e: ActivityNotFoundException) {
            prefs.installingVersionCode = 0
            _status.value = UpdateStatus.Failed(name, R.string.upd_install_failed)
          }
          return
        }
        // In the background Android wants a confirmation (the first update after a browser install,
        // or a device that never allows it): drop the session and tell the user.
        if (sessionId >= 0) runCatching { app.packageManager.packageInstaller.abandonSession(sessionId) }
        prefs.installingVersionCode = 0
        prefs.needsConfirmVersionCode = versionCode
        _status.value = waiting
        manifest?.let { notifyIfDue(app, it) }
      }
      PackageInstaller.STATUS_FAILURE_ABORTED -> {
        // The user backed out of Android's confirmation; "Install" tries again.
        pendingConfirm = null
        prefs.installingVersionCode = 0
        _status.value = waiting
      }
      else -> {
        Log.w(TAG, "install of $versionCode failed: $status $message")
        pendingConfirm = null
        prefs.installingVersionCode = 0
        if (silent) {
          prefs.addSilentFailure(versionCode)
          _status.value = waiting
          manifest?.let { notifyIfDue(app, it) }
        } else {
          _status.value = UpdateStatus.Failed(name, installStatusText(status))
        }
      }
    }
  }

  /** First start of the new version: clean up, and say so if Caduceus installed it itself. */
  internal fun onReplaced(context: Context) {
    val app = context.applicationContext
    val prefs = UpdatePrefs(app)
    val installed = prefs.installingVersionCode
    if (installed != 0) prefs.installingVersionCode = 0
    File(app.cacheDir, UPDATE_DIR).listFiles()?.forEach { it.delete() }
    if (installed == BuildConfig.VERSION_CODE) UpdateNotifier.showUpdated(app, BuildConfig.VERSION_NAME)
    else UpdateNotifier.cancel(app)
  }

  private fun notifyIfDue(context: Context, manifest: UpdateManifest) {
    val prefs = UpdatePrefs(context)
    if (!UpdatePolicy.shouldNotify(prefs.backgroundCheck, manifest.versionCode, BuildConfig.VERSION_CODE, prefs.notifiedVersionCode)) return
    // Not remembered when it could not be shown, so allowing notifications later still brings it.
    if (UpdateNotifier.showAvailable(context, manifest.versionName)) prefs.notifiedVersionCode = manifest.versionCode
  }

  private fun canRequestInstalls(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

  /** Is this install signed with the GitHub key? Unreadable counts as yes: Android has the last word. */
  internal fun signerMatches(context: Context): Boolean = signerMatchesCache ?: run {
    val mine = runCatching { installedSignerSha256(context) }.getOrElse { emptyList() }
    (mine.isEmpty() || BuildConfig.UPDATE_SIGNER_SHA256 in mine).also { signerMatchesCache = it }
  }

  @Suppress("DEPRECATION")
  @SuppressLint("PackageManagerGetSignatures")
  private fun installedSignerSha256(context: Context): List<String> {
    val pm = context.packageManager
    val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val signing = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return emptyList()
      // A rotated key keeps its history; the release key anywhere in it means updates install.
      (if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory)?.toList().orEmpty()
    } else {
      // Android 8.x: only compared with our own release certificate, never trusted on its own.
      pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.toList().orEmpty()
    }
    return sigs.map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
  }

  /** Null when [apk] is Caduceus at exactly the manifest's versionCode; otherwise the reason. */
  private fun archiveProblem(context: Context, apk: File, manifest: UpdateManifest): Int? {
    val info = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: return R.string.upd_not_apk
    if (info.packageName != context.packageName) return R.string.upd_wrong_app
    if (PackageInfoCompat.getLongVersionCode(info) != manifest.versionCode.toLong()) return R.string.upd_wrong_version
    return null
  }

  /** https only, no switching to http on a redirect (github.com → release-assets host). */
  private fun client(context: Context): OkHttpClient = context.container.http.newBuilder().followSslRedirects(false).build()

  private fun fetchManifest(context: Context): UpdateManifest? = try {
    client(context).newCall(Request.Builder().url(UpdateManifest.latestUrl(BuildConfig.UPDATE_REPO)).build()).execute().use { resp ->
      if (!resp.isSuccessful) return null
      val body = resp.body ?: return null
      if (body.contentLength() > UpdateManifest.MAX_MANIFEST_BYTES) return null
      val bytes = body.byteStream().use { it.readNBytesCompat(UpdateManifest.MAX_MANIFEST_BYTES) }
      UpdateManifest.parse(String(bytes, Charsets.UTF_8))
    }
  } catch (e: Exception) {
    Log.i(TAG, "update check failed: $e")
    null
  }

  private suspend fun download(context: Context, manifest: UpdateManifest): File = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    readyFile = null
    readyVersionCode = 0
    val target = File(dir, manifest.apkName)
    val digest = MessageDigest.getInstance("SHA-256")
    try {
      client(context).newCall(Request.Builder().url(manifest.apkUrl(BuildConfig.UPDATE_REPO)).build()).execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
        var received = 0L
        var lastReported = -1
        resp.body!!.byteStream().use { input ->
          target.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
              val n = input.read(buffer)
              if (n < 0) break
              received += n
              if (received > manifest.sizeBytes) throw IOException("verify: larger than announced")
              digest.update(buffer, 0, n)
              output.write(buffer, 0, n)
              val percent = (received * 100 / manifest.sizeBytes).toInt()
              if (percent != lastReported) {
                lastReported = percent
                _status.value = UpdateStatus.Downloading(manifest.versionName, percent / 100f)
              }
            }
          }
        }
        if (received != manifest.sizeBytes || hex(digest.digest()) != manifest.sha256) throw IOException("verify: size or SHA-256 mismatch")
      }
      target
    } catch (e: Exception) {
      target.delete()
      throw e
    }
  }

  private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val buffer = ByteArray(max)
    var total = 0
    while (total < max) {
      val n = read(buffer, total, max - total)
      if (n < 0) break
      total += n
    }
    return buffer.copyOf(total)
  }

  internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

  /** A previous run's APK is of no use once a check has an answer. */
  private fun cleanLeftovers(context: Context) {
    if (downloadJob?.isActive == true || downloading.get() || readyFile != null) return
    File(context.cacheDir, UPDATE_DIR).listFiles()?.forEach { it.delete() }
  }
}
