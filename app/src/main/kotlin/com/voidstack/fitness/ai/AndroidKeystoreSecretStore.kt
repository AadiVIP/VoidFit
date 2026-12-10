package com.voidstack.fitness.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted-at-rest storage for the optional BYOK API key.
 *
 * **Why not `EncryptedSharedPreferences`:** `androidx.security:security-crypto`
 * is deprecated, and its file-based keystore wrapper is the part Google stopped
 * recommending. This uses the Android Keystore directly: the AES-256 key never
 * leaves the TEE/StrongBox, and only ciphertext is written to a private file.
 *
 * **Threat model, stated honestly.** This protects the key at rest — a backup
 * pulled off the device, a root-level file copy taken while the app is not
 * running, or a forensic image. It does **not** defend against a compromised
 * process with the app's own identity; nothing on-device can. What it does buy is
 * that the key is never in plaintext in a DataStore file, a bug report, a log or
 * a JSON export.
 *
 * The ciphertext file is excluded from backup rules on purpose: a restored blob
 * encrypted with a key from a *different* device's keystore would be permanently
 * undecryptable, and silently losing the key is friendlier than an unopenable
 * file plus a crash on first launch.
 *
 * The key id is prefixed with the application id so a debug and a release build
 * (different package ids) hold independent keys and cannot read each other's
 * payloads.
 */
interface SecureKeyStore {
    /** True when a decryptable key is stored. */
    fun hasKey(): Boolean

    /** The plaintext key, or null when nothing is stored / it cannot be read. */
    fun read(): String?

    /** Replaces the stored key; blank clears it. */
    fun write(key: String?)

    fun clear() = write(null)
}

/**
 * Keystore-backed implementation.
 *
 * Every operation swallows its own failures and degrades to "no key": a Keystore
 * that has been invalidated (device credential reset, OS bug, restored file) must
 * produce "configure your key again", not a crash inside Settings.
 */
class AndroidKeystoreSecretStore(
    context: Context,
    private val alias: String = "${context.packageName}.ai_api_key",
) : SecureKeyStore {

    private val appContext = context.applicationContext
    private val file = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val entryKey = "ciphertext_$alias"

    override fun hasKey(): Boolean = read()?.isNotBlank() == true

    override fun read(): String? = runCatching {
        val encoded = file.getString(entryKey, null) ?: return null
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        // Layout: [12-byte IV][ciphertext+tag]
        if (payload.size <= IV_BYTES) return null
        val iv = payload.copyOfRange(0, IV_BYTES)
        val ciphertext = payload.copyOfRange(IV_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8).takeIf { it.isNotBlank() }
    }.getOrNull()

    override fun write(key: String?) {
        val cleaned = key?.trim().orEmpty()
        if (cleaned.isEmpty()) {
            clearStored()
            return
        }
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            // A fresh IV per write: GCM with a reused IV is a catastrophic failure
            // mode, not a minor one, so it is generated rather than derived.
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val ciphertext = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            val payload = cipher.iv + ciphertext
            file.edit()
                .putString(entryKey, Base64.encodeToString(payload, Base64.NO_WRAP))
                .apply()
        }.onFailure {
            // Cannot encrypt means cannot persist. Drop any stale blob so the UI's
            // "key present" state cannot disagree with what is readable.
            clearStored()
        }
    }

    private fun clearStored() {
        runCatching { file.edit().remove(entryKey).apply() }
    }

    /**
     * The AES key, created on first use.
     *
     * `setUserAuthenticationRequired(false)` is deliberate: the app must be able
     * to sync and log in the background without a biometric prompt, and a key
     * gated behind an authentication every 15 minutes would break the WorkManager
     * sync it exists to support.
     */
    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val PREFS_NAME = "voidfit_secure"
    }
}
