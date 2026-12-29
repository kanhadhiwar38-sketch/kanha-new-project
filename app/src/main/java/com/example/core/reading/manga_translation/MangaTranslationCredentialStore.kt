/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/manga_translation/manga_translation_credential_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.manga_translation

import android.content.Context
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
 * Narrow secure-storage boundary so provider keys can be tested without
 * invoking the Android Keystore or SharedPreferences.
 */
interface MangaTranslationSecureStorage {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
    suspend fun delete(key: String)
}

/**
 * Android Keystore-backed AES-256-GCM encrypted credential store replacing
 * `FlutterSecureStorage` on Android.
 */
class AndroidMangaTranslationSecureStorage(
    private val contextProvider: () -> Context? = { MangaTranslationCredentialStore.appContextProvider?.invoke() },
) : MangaTranslationSecureStorage {
    private val prefs: SharedPreferences?
        get() = contextProvider()?.applicationContext?.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE,
        )

    override suspend fun read(key: String): String? {
        val store = prefs ?: return null
        val encoded = store.getString(key, null) ?: return null
        return try {
            val parts = encoded.split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun write(key: String, value: String) {
        val store = prefs ?: return
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(
            cipher.doFinal(value.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP,
        )
        store.edit().putString(key, "$ivB64:$ctB64").apply()
    }

    override suspend fun delete(key: String) {
        prefs?.edit()?.remove(key)?.apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "zangetsu_manga_translation_aes_key"
        private const val PREFS_NAME = "zangetsu_manga_translation_creds"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

/** Stores user-owned AI provider credentials in the platform secure store. */
class MangaTranslationCredentialStore(
    private val storage: MangaTranslationSecureStorage = AndroidMangaTranslationSecureStorage(),
) {
    /** Reads an API key, or `null` for Google because it does not need a key. */
    suspend fun read(provider: MangaOnlineTranslationProvider): String? {
        val key = storageKey(provider) ?: return null
        return storage.read(key)
    }

    /** Whether [provider] has a non-empty key configured. */
    suspend fun isConfigured(provider: MangaOnlineTranslationProvider): Boolean =
        !read(provider).isNullOrBlank()

    /** Saves a non-empty API key for Gemini or Groq. */
    suspend fun write(provider: MangaOnlineTranslationProvider, value: String) {
        val key = storageKey(provider)
        val normalized = value.trim()
        require(key != null && normalized.isNotEmpty()) {
            "A provider API key is required."
        }
        storage.write(key, normalized)
    }

    /** Removes the selected provider's saved key. */
    suspend fun delete(provider: MangaOnlineTranslationProvider) {
        val key = storageKey(provider) ?: return
        storage.delete(key)
    }

    private fun storageKey(provider: MangaOnlineTranslationProvider): String? =
        when (provider) {
            MangaOnlineTranslationProvider.GOOGLE -> null
            MangaOnlineTranslationProvider.GEMINI -> "manga_translation_gemini_api_key"
            MangaOnlineTranslationProvider.GROQ -> "manga_translation_groq_api_key"
        }

    companion object {
        /** Context hook wired during app bootstrap for Keystore preferences access. */
        @Volatile
        var appContextProvider: (() -> Context?)? = null
    }
}
