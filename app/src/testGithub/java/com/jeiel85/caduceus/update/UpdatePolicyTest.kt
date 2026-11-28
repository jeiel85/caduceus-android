package com.jeiel85.caduceus.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Pins the GitHub updater's public `update.json` contract and its install/notify rules (D-012). */
@RunWith(RobolectricTestRunner::class)
class UpdatePolicyTest {
  private val sha = "a".repeat(64)

  private fun json(code: Any = 5, name: String = "0.2.1", apk: String = "caduceus-v0.2.1.apk", sha256: String = sha, size: Any = 4_695_364) =
    """{"versionCode":$code,"versionName":"$name","apk":"$apk","sha256":"$sha256","size":$size}"""

  @Test fun manifestParsesAndBuildsItsOwnUrl() {
    val m = UpdateManifest.parse(json(sha256 = sha.uppercase()))!!
    assertEquals(UpdateManifest(5, "0.2.1", "caduceus-v0.2.1.apk", sha, 4_695_364), m)
    assertEquals("https://github.com/jeiel85/caduceus-android/releases/download/v0.2.1/caduceus-v0.2.1.apk", m.apkUrl("jeiel85/caduceus-android"))
    assertEquals("https://github.com/jeiel85/caduceus-android/releases/latest/download/update.json", UpdateManifest.latestUrl("jeiel85/caduceus-android"))
  }

  @Test fun manifestRejectsAnythingElse() {
    listOf(
      json(code = 0), json(name = "0.2"), json(name = "v0.2.1"), json(apk = "../evil.apk"), json(apk = ".hidden.apk"),
      json(apk = "caduceus.zip"), json(apk = "https://evil.example/x.apk"), json(sha256 = "abc"), json(size = 0),
      json(size = UpdateManifest.MAX_APK_BYTES + 1), "not json", """{"versionCode":5}""",
    ).forEach { assertNull(it, UpdateManifest.parse(it)) }
  }

  @Test fun recheckAfterSixHours() {
    val now = 1_000_000_000L
    assertTrue(UpdatePolicy.isStale(0, now))
    assertFalse(UpdatePolicy.isStale(now - UpdatePolicy.RECHECK_MILLIS + 1, now))
    assertTrue(UpdatePolicy.isStale(now - UpdatePolicy.RECHECK_MILLIS, now))
    assertTrue("clock went back", UpdatePolicy.isStale(now + 1, now))
  }

  private fun silent(
    autoInstall: Boolean = true, sdk: Int = 34, visible: Boolean = false, signer: Boolean = true, canInstall: Boolean = true,
    offered: Int = 5, needsConfirm: Int = 0, failedVersion: Int = 0, failedAttempts: Int = 0,
  ) = UpdatePolicy.shouldInstallSilently(autoInstall, sdk, visible, signer, canInstall, offered, needsConfirm, failedVersion, failedAttempts)

  @Test fun silentInstallOnlyWhenEverythingAllowsIt() {
    assertTrue(silent())
    assertFalse(silent(autoInstall = false))
    assertFalse(silent(sdk = 30))
    assertFalse("never under the user's fingers", silent(visible = true))
    assertFalse(silent(signer = false))
    assertFalse(silent(canInstall = false))
    assertFalse(silent(needsConfirm = 5))
    assertTrue(silent(failedVersion = 5, failedAttempts = 1))
    assertFalse(silent(failedVersion = 5, failedAttempts = 2))
    assertTrue("failures of another version do not count", silent(failedVersion = 4, failedAttempts = 9))
  }

  @Test fun notifyOncePerNewerVersion() {
    assertTrue(UpdatePolicy.shouldNotify(true, 5, 4, 0))
    assertFalse(UpdatePolicy.shouldNotify(false, 5, 4, 0))
    assertFalse(UpdatePolicy.shouldNotify(true, 5, 5, 0))
    assertFalse(UpdatePolicy.shouldNotify(true, 5, 4, 5))
  }

  @Test fun statusOffersUpdate() {
    assertTrue(UpdateStatus.Available("0.2.1", 5).offersUpdate)
    assertTrue(UpdateStatus.Failed("0.2.1", 0).offersUpdate)
    assertFalse(UpdateStatus.UpToDate.offersUpdate)
    assertFalse(UpdateStatus.CheckFailed(0).offersUpdate)
  }

  @Test fun hexIsLowerCase() = assertEquals("00ff10", GithubUpdates.hex(byteArrayOf(0, -1, 16)))
}
