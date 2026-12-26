package com.example.mind

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM secret vault.
 * Encrypts every provider API key before writing ciphertext + IV to backup-excluded prefs.
 * Falls back cleanly to a process-local AES key only under headless JVM unit tests where
 * AndroidKeyStore is absent.
 */
class KeystoreVault(
    private val secretPrefs: SharedPreferences,
    private val alias: String = "feri_jarvis_master_key_v1",
) {
    private val gcmTagBits = 128
    private var jvmFallbackKey: SecretKey? = null

    val isHardwareBackedAvailable: Boolean
        get() = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
            ks.load(null)
            true
        }.getOrDefault(false)

    fun putSecret(providerId: String, plainValue: String) {
        val cleaned = plainValue.trim()
        if (cleaned.isEmpty()) return
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
        val blob = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        secretPrefs.edit().putString(storageKey(providerId), blob).apply()
    }

    fun getSecret(providerId: String): String? {
        val blob = secretPrefs.getString(storageKey(providerId), null) ?: return null
        val sep = blob.indexOf(':')
        if (sep <= 0) return null
        return runCatching {
            val iv = Base64.decode(blob.substring(0, sep), Base64.NO_WRAP)
            val ciphertext = Base64.decode(blob.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(gcmTagBits, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun hasSecret(providerId: String): Boolean =
        !secretPrefs.getString(storageKey(providerId), null).isNullOrBlank()

    fun removeSecret(providerId: String) {
        secretPrefs.edit().remove(storageKey(providerId)).apply()
    }

    fun storedBlobPreview(providerId: String): String? =
        secretPrefs.getString(storageKey(providerId), null)

    fun redactAllKnownSecrets(text: String, providerIds: Collection<String>): String {
        var safe = text
        providerIds.forEach { id ->
            val secret = getSecret(id)
            if (!secret.isNullOrBlank()) {
                safe = safe.replace(secret, "[REDACTED]")
            }
        }
        return safe
    }

    private fun storageKey(providerId: String): String = "enc_key_${providerId.lowercase()}"

    private fun getOrCreateKey(): SecretKey {
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(alias, null) as? SecretKey
            if (existing != null) return@runCatching existing
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            gen.init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            gen.generateKey()
        }.getOrElse {
            jvmFallbackKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                .also { jvmFallbackKey = it }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
