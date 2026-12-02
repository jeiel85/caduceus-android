package com.jeiel85.caduceus.data.ssh

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import com.jeiel85.caduceus.data.model.SshAuth
import com.jeiel85.caduceus.data.model.SshConfig
import java.security.MessageDigest
import java.util.Base64

class HostKeyChangedException(val expected: String, val actual: String) :
  Exception("The SSH server's host key changed. Expected $expected, got $actual.")

/**
 * Local port forward `127.0.0.1:<ephemeral> → remoteHost:remotePort` over SSH, so a dashboard
 * that only listens on the server's loopback (Hermes' default) is reachable without exposing it.
 *
 * Host keys are trust-on-first-use: the first fingerprint is reported through [acceptedFingerprint]
 * for the caller to save; later connects refuse a different key *during key exchange*, before
 * any password or key is sent.
 */
class SshTunnel(
  private val config: SshConfig,
  private val password: String?,
  private val privateKey: String?,
  private val passphrase: String?,
) {
  private var session: Session? = null

  /** SHA256:<base64> of the server key seen on the last successful [open]. */
  var acceptedFingerprint: String? = null
    private set

  val isOpen: Boolean get() = session?.isConnected == true

  /** Connects and returns the local port to talk HTTP to. Blocking. */
  fun open(): Int {
    val jsch = JSch()
    if (config.auth == SshAuth.PRIVATE_KEY) {
      val key = privateKey ?: error("No private key saved for this server")
      jsch.addIdentity("caduceus", key.toByteArray(), null, passphrase?.toByteArray())
    }
    jsch.hostKeyRepository = TofuRepository(config.hostKeyFingerprint) { acceptedFingerprint = it }
    val s = jsch.getSession(config.user, config.host, config.port)
    if (config.auth == SshAuth.PASSWORD) s.setPassword(password ?: "")
    s.userInfo = SilentUserInfo
    s.setConfig("PreferredAuthentications", if (config.auth == SshAuth.PASSWORD) "password,keyboard-interactive" else "publickey")
    s.setServerAliveInterval(15_000)
    s.setServerAliveCountMax(3)
    s.timeout = 15_000
    s.connect(15_000)
    val port = try {
      s.setPortForwardingL("127.0.0.1", 0, config.remoteHost, config.remotePort)
    } catch (e: Exception) {
      // Signed in but the forward was refused: the session is not kept, so close it here.
      runCatching { s.disconnect() }
      throw e
    }
    session = s
    return port
  }

  fun close() {
    runCatching { session?.disconnect() }
    session = null
  }

  companion object {
    fun fingerprint(key: ByteArray): String =
      "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(key))
  }
}

private object SilentUserInfo : UserInfo {
  override fun getPassphrase(): String? = null
  override fun getPassword(): String? = null
  override fun promptPassword(message: String?) = false
  override fun promptPassphrase(message: String?) = false
  override fun promptYesNo(message: String?) = false
  override fun showMessage(message: String?) {}
}

/** Accepts exactly one fingerprint (or the first one seen when none is pinned yet). */
private class TofuRepository(
  private val pinned: String?,
  private val onAccepted: (String) -> Unit,
) : HostKeyRepository {
  override fun check(host: String?, key: ByteArray): Int {
    val fp = SshTunnel.fingerprint(key)
    return when {
      pinned == null || pinned == fp -> { onAccepted(fp); HostKeyRepository.OK }
      else -> throw HostKeyChangedException(pinned, fp)
    }
  }
  override fun add(hostkey: HostKey?, ui: UserInfo?) {}
  override fun remove(host: String?, type: String?) {}
  override fun remove(host: String?, type: String?, key: ByteArray?) {}
  override fun getKnownHostsRepositoryID(): String = "caduceus-tofu"
  override fun getHostKey(): Array<HostKey> = emptyArray()
  override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}
