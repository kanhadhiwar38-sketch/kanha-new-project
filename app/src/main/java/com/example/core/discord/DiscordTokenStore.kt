/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/discord/discord_token_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.discord

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.core.di.sl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Exact Kotlin port of `DiscordTokenStore` from
 * `lib/core/discord/discord_token_store.dart`.
 *
 * Secure storage for the Discord user token using Android Keystore AES-256-GCM.
 */
object DiscordTokenStore {
    private const val PREF_FILE = "zangetsu_discord_secure"
    private const val KEY = "discord_user_token"
    private const val KEYSTORE_ALIAS = "zangetsu_discord_token_key"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    @Volatile
    private var memoryFallback: String? = null

    suspend fun read(): String? = withContext(Dispatchers.IO) {
        val ctx = sl.getOrNull<Context>() ?: return@withContext memoryFallback
        val encoded = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .getString(KEY, null)
            ?: return@withContext null
        decrypt(encoded)
    }

    suspend fun write(token: String) = withContext(Dispatchers.IO) {
        val ctx = sl.getOrNull<Context>()
        if (ctx == null) {
            memoryFallback = token
            return@withContext
        }
        val encrypted = encrypt(token)
        ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, encrypted)
            .apply()
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        memoryFallback = null
        val ctx = sl.getOrNull<Context>() ?: return@withContext
        ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY)
            .apply()
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            gen.generateKey()
        }
    }.getOrNull()

    private fun encrypt(plain: String): String {
        val key = getOrCreateKey() ?: return "p:${Base64.encodeToString(plain.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}"
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val out = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, out, 0, iv.size)
        System.arraycopy(cipherBytes, 0, out, iv.size, cipherBytes.size)
        return "k:${Base64.encodeToString(out, Base64.NO_WRAP)}"
    }

    private fun decrypt(encoded: String): String? = runCatching {
        if (encoded.startsWith("p:")) {
            return@runCatching String(Base64.decode(encoded.substring(2), Base64.NO_WRAP), Charsets.UTF_8)
        }
        if (encoded.startsWith("k:")) {
            val raw = Base64.decode(encoded.substring(2), Base64.NO_WRAP)
            if (raw.size <= GCM_IV_BYTES) return@runCatching null
            val key = getOrCreateKey() ?: return@runCatching null
            val iv = raw.copyOfRange(0, GCM_IV_BYTES)
            val cipherBytes = raw.copyOfRange(GCM_IV_BYTES, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            return@runCatching String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }
        null
    }.getOrNull()
}
