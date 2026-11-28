package com.jeiel85.caduceus.data.store

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts small secrets (passwords, tokens, SSH keys) before they touch disk. */
interface SecretBox {
  fun seal(plain: String): String
  fun open(sealed: String): String?
  /** True when [sealed] can never be opened again (the key is gone), as opposed to a passing error. */
  fun isLost(sealed: String): Boolean = open(sealed) == null
}

/**
 * AES-256-GCM with a non-exportable key in the Android Keystore. The key never leaves the
 * secure hardware (or TEE), so a copied preferences file is useless on another device.
 * If the key is lost (e.g. the user cleared credentials) [open] returns null and the
 * caller asks the user to sign in again instead of crashing.
 */
class KeystoreSecretBox(private val alias: String = "caduceus.secrets.v1") : SecretBox {
  private fun key(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getKey(alias, null) as? SecretKey)?.let { return it }
    val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    gen.init(
      KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build(),
    )
    return gen.generateKey()
  }

  override fun seal(plain: String): String {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key())
    val iv = cipher.iv
    val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
  }

  override fun open(sealed: String): String? = runCatching { decrypt(sealed) }.getOrNull()

  /**
   * Only a failed tag check (the key was replaced, so [key] made a new one) or a key the system
   * invalidated counts as lost; a transient Keystore error must not make the caller delete secrets.
   */
  override fun isLost(sealed: String): Boolean = try {
    decrypt(sealed); false
  } catch (e: javax.crypto.AEADBadTagException) {
    true
  } catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) {
    true
  } catch (e: java.security.UnrecoverableKeyException) {
    true
  } catch (e: Exception) {
    false
  }

  private fun decrypt(sealed: String): String {
    val raw = Base64.decode(sealed, Base64.NO_WRAP)
    val iv = raw.copyOfRange(0, 12)
    val ct = raw.copyOfRange(12, raw.size)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
    return String(cipher.doFinal(ct), Charsets.UTF_8)
  }
}
