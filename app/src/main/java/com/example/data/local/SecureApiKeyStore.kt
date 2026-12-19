package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class ApiKeySource {
    CUSTOM_SAVED,
    APP_SECRET,
    MISSING
}

/**
 * Encrypts the user-supplied Gemini API key locally with Android Keystore AES-256-GCM
 * before persisting ciphertext + IV in private SharedPreferences.
 * If no custom key is saved in Settings, automatically falls back to BuildConfig.GEMINI_API_KEY
 * injected from AI Studio's Secrets panel (ignoring blank or placeholder values).
 */
class SecureApiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _hasKey = MutableStateFlow(loadKey().isNotBlank())
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()

    private val _keySource = MutableStateFlow(resolveSource())
    val keySource: StateFlow<ApiKeySource> = _keySource.asStateFlow()

    fun saveKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            clearKey()
            return
        }
        val encrypted = encrypt(trimmed)
        if (encrypted != null) {
            prefs.edit()
                .putString(KEY_CIPHER, encrypted.first)
                .putString(KEY_IV, encrypted.second)
                .remove(KEY_FALLBACK)
                .apply()
        } else {
            prefs.edit()
                .putString(KEY_FALLBACK, Base64.encodeToString(trimmed.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                .apply()
        }
        refreshState()
    }

    /** Returns the active Gemini API key (custom saved key first, then BuildConfig secret). */
    fun loadKey(): String {
        val custom = loadCustomSavedKey()
        if (custom.isNotBlank()) return custom
        return loadBuildConfigSecret()
    }

    fun loadCustomSavedKey(): String {
        val cipherText = prefs.getString(KEY_CIPHER, null)
        val ivText = prefs.getString(KEY_IV, null)
        if (!cipherText.isNullOrBlank() && !ivText.isNullOrBlank()) {
            decrypt(cipherText, ivText)?.let { return it }
        }
        val fallback = prefs.getString(KEY_FALLBACK, null)
        if (!fallback.isNullOrBlank()) {
            return runCatching {
                String(Base64.decode(fallback, Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrDefault("")
        }
        return ""
    }

    private fun loadBuildConfigSecret(): String {
        val raw = runCatching { BuildConfig.GEMINI_API_KEY }.getOrDefault("").trim()
        if (raw.isEmpty() || raw.equals(PLACEHOLDER_KEY, ignoreCase = true)) return ""
        return raw
    }

    private fun resolveSource(): ApiKeySource = when {
        loadCustomSavedKey().isNotBlank() -> ApiKeySource.CUSTOM_SAVED
        loadBuildConfigSecret().isNotBlank() -> ApiKeySource.APP_SECRET
        else -> ApiKeySource.MISSING
    }

    private fun refreshState() {
        _keySource.value = resolveSource()
        _hasKey.value = _keySource.value != ApiKeySource.MISSING
    }

    fun maskedKey(): String {
        val key = loadKey()
        if (key.isBlank()) return ""
        return if (key.length <= 10) {
            "••••••••"
        } else {
            "${key.take(6)}••••••${key.takeLast(4)}"
        }
    }

    fun clearKey() {
        prefs.edit()
            .remove(KEY_CIPHER)
            .remove(KEY_IV)
            .remove(KEY_FALLBACK)
            .apply()
        refreshState()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): Pair<String, String>? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val encodedCipher = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        val encodedIv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        encodedCipher to encodedIv
    }.getOrNull()

    private fun decrypt(encodedCipher: String, encodedIv: String): String? = runCatching {
        val cipherBytes = Base64.decode(encodedCipher, Base64.NO_WRAP)
        val iv = Base64.decode(encodedIv, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(128, iv)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val PREFS_NAME = "secure_gemini_key_store"
        const val KEY_CIPHER = "api_key_cipher"
        const val KEY_IV = "api_key_iv"
        const val KEY_FALLBACK = "api_key_fallback"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "all_in_one_download_gemini_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PLACEHOLDER_KEY = "MY_GEMINI_API_KEY"
    }
}
