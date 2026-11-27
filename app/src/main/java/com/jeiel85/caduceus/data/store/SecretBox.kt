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

  override fun open(sealed: String): String? = runCatching {
    val raw = Base64.decode(sealed, Base64.NO_WRAP)
    val iv = raw.copyOfRange(0, 12)
    val ct = raw.copyOfRange(12, raw.size)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
    String(cipher.doFinal(ct), Charsets.UTF_8)
  }.getOrNull()
}
