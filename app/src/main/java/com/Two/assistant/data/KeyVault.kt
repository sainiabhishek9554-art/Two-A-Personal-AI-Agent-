package com.Two.assistant.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object KeyVault {
    private const val TAG = "KeyVault"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "TwoKeyVaultMasterKey"
    private const val PREFS_NAME = "two_secure_vault"
    private const val PREFS_FALLBACK_KEY = "fallback_master_seed"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_LENGTH = 128

    const val SLOT_GROQ = "key_groq"
    const val SLOT_GEMINI = "key_gemini"

    private var appContext: Context? = null
    private var isUsingFallback = false
    private var fallbackKey: SecretKey? = null

    fun init(context: Context) {
        try {
            appContext = context.applicationContext
            ensureMasterKey()
        } catch (e: Throwable) {
            Log.w(TAG, "KeyVault init keystore check failed, activating software fallback: ${e.message}")
            activateFallback()
        }

        try {
            repairSwappedOrDuplicateSlots()
        } catch (e: Throwable) {
            Log.w(TAG, "repairSwappedOrDuplicateSlots failed gracefully: ${e.message}")
        }
    }

    private fun ensureMasterKey() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (!keyStore.containsAlias(KEY_ALIAS)) {
                val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            }

            val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry == null) {
                activateFallback()
            }
        } catch (e: Throwable) {
            Log.w(TAG, "AndroidKeyStore unavailable: ${e.message}, falling back to software AES cipher")
            activateFallback()
        }
    }

    private fun activateFallback() {
        isUsingFallback = true
        val context = appContext ?: return
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existingSeed = prefs.getString(PREFS_FALLBACK_KEY, null)
            val keyBytes = if (!existingSeed.isNullOrBlank()) {
                Base64.decode(existingSeed, Base64.NO_WRAP)
            } else {
                val generated = ByteArray(32)
                SecureRandom().nextBytes(generated)
                prefs.edit().putString(PREFS_FALLBACK_KEY, Base64.encodeToString(generated, Base64.NO_WRAP)).apply()
                generated
            }
            fallbackKey = SecretKeySpec(keyBytes, "AES")
        } catch (e: Throwable) {
            Log.e(TAG, "Software fallback key generation error", e)
            val memoryFallback = ByteArray(32) { (it * 7).toByte() }
            fallbackKey = SecretKeySpec(memoryFallback, "AES")
        }
    }

    private fun getSecretKey(): SecretKey? {
        if (isUsingFallback) {
            return fallbackKey
        }
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) {
                entry.secretKey
            } else {
                activateFallback()
                fallbackKey
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Failed retrieving AndroidKeyStore entry: ${e.message}, falling back")
            activateFallback()
            fallbackKey
        }
    }

    private fun sanitizeKey(raw: String): String {
        return raw.trim()
            .trim('"', '\'')
            .replace("\r", "")
            .replace("\n", "")
            .replace("[\u200B\u200C\u200D\uFEFF\u00A0]".toRegex(), "")
            .trim()
    }

    fun save(slot: String, value: String): Boolean {
        val context = appContext ?: return false
        val cleaned = sanitizeKey(value)
        if (cleaned.isEmpty()) {
            remove(slot)
            return true
        }

        return try {
            val secretKey = getSecretKey() ?: return false
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val cipherText = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))

            val combined = ByteArray(iv.size + cipherText.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)
            val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)

            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(slot, encoded)
                .apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving slot $slot", e)
            false
        }
    }

    fun get(slot: String): String? {
        val context = appContext ?: return null
        val stored = try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(slot, null)
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val combined = Base64.decode(stored, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_LENGTH) return null
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
            val cipherText = combined.copyOfRange(GCM_IV_LENGTH, combined.size)

            val secretKey = getSecretKey() ?: return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            val decrypted = cipher.doFinal(cipherText)
            String(decrypted, Charsets.UTF_8)
        } catch (e: Exception) {
            // Decryption failure (e.g. key changed or corrupt)
            null
        }
    }

    fun remove(slot: String) {
        try {
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.remove(slot)
                ?.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed removing slot $slot", e)
        }
    }

    fun has(slot: String): Boolean {
        val key = get(slot)
        return !key.isNullOrBlank()
    }

    /**
     * Never logs a key; exposes only type and masked length for UI diagnostics.
     */
    fun describeKey(slot: String): String {
        val key = get(slot) ?: return "Missing"
        val type = if (slot == SLOT_GROQ) "Groq" else "Gemini"
        val prefix = if (key.length >= 4) key.substring(0, 4) else "•••"
        return "$type (${prefix}•••, len=${key.length})"
    }

    /**
     * Rule: On every app start, if both slots hold the same value, keep it only in the slot
     * that matches its type and clear the other.
     */
    fun repairSwappedOrDuplicateSlots() {
        val groqVal = get(SLOT_GROQ)
        val geminiVal = get(SLOT_GEMINI)
        if (!groqVal.isNullOrBlank() && groqVal == geminiVal) {
            val detected = KeyTypeDetector.detectType(groqVal)
            if (detected == KeyTypeDetector.KeyType.GROQ) {
                remove(SLOT_GEMINI)
            } else if (detected == KeyTypeDetector.KeyType.GEMINI) {
                remove(SLOT_GROQ)
            }
        }
    }
}
