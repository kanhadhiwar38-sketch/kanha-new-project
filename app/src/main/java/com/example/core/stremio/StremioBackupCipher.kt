/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_backup_cipher.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class StremioBackupException(
    override val message: String,
) : Exception(message) {
    override fun toString(): String = message
}

object StremioBackupCipher {
    const val FORMAT = "stremio-password-v1"
    const val MAX_BYTES = 1024 * 1024
    private const val PBKDF2_ITERATIONS = 310_000
    private const val KEY_BYTES = 32

    private val secureRandom = SecureRandom()

    suspend fun encrypt(
        data: Map<String, Any?>,
        password: String,
    ): Map<String, Any?> = withContext(Dispatchers.Default) {
        encryptSync(data, password)
    }

    suspend fun decrypt(
        data: Map<String, Any?>,
        password: String,
    ): Map<String, Any?> = withContext(Dispatchers.Default) {
        decryptSync(data, password)
    }

    private fun randomBytes(length: Int): ByteArray = ByteArray(length).also {
        secureRandom.nextBytes(it)
    }

    /**
     * RFC 2898 PBKDF2-HMAC-SHA256 implemented directly with [Mac] so it works
     * cleanly on `minSdk = 24` (where `SecretKeyFactory("PBKDF2WithHmacSHA256")`
     * is unavailable before API 26).
     */
    private fun deriveKey(password: String, salt: ByteArray): ByteArray {
        if (password.length < 8 || password.length > 1024) {
            throw StremioBackupException(
                "Use a backup password with at least 8 characters.",
            )
        }
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(password.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)

        val blockInput = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, blockInput, 0, salt.size)
        blockInput[salt.size] = 0
        blockInput[salt.size + 1] = 0
        blockInput[salt.size + 2] = 0
        blockInput[salt.size + 3] = 1

        var u = mac.doFinal(blockInput)
        val out = u.copyOf()
        for (iter in 2..PBKDF2_ITERATIONS) {
            u = mac.doFinal(u)
            for (i in 0 until KEY_BYTES) {
                out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
            }
        }
        return out
    }

    private fun encryptSync(
        data: Map<String, Any?>,
        password: String,
    ): Map<String, Any?> {
        val bytes = JSONObject(data).toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) {
            throw StremioBackupException("Addon backup is too large.")
        }
        val salt = randomBytes(16)
        val nonce = randomBytes(12)
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, nonce),
        )
        cipher.updateAAD(FORMAT.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(bytes)
        return linkedMapOf(
            "format" to FORMAT,
            "salt" to salt.toByteString().base64(),
            "nonce" to nonce.toByteString().base64(),
            "ciphertext" to ciphertext.toByteString().base64(),
        )
    }

    private fun decryptSync(
        data: Map<String, Any?>,
        password: String,
    ): Map<String, Any?> {
        try {
            val serialized = JSONObject(data).toString()
            if (data["format"] != FORMAT || serialized.length > MAX_BYTES * 2) {
                throw IllegalArgumentException("Invalid envelope format")
            }
            val salt = (data["salt"] as String).decodeBase64()?.toByteArray()
                ?: throw IllegalArgumentException("Invalid salt")
            val nonce = (data["nonce"] as String).decodeBase64()?.toByteArray()
                ?: throw IllegalArgumentException("Invalid nonce")
            val ciphertext = (data["ciphertext"] as String).decodeBase64()?.toByteArray()
                ?: throw IllegalArgumentException("Invalid ciphertext")
            if (salt.size != 16 || nonce.size != 12 || ciphertext.size > MAX_BYTES + 16) {
                throw IllegalArgumentException("Invalid field lengths")
            }
            val key = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, nonce),
            )
            cipher.updateAAD(FORMAT.toByteArray(Charsets.UTF_8))
            val plain = cipher.doFinal(ciphertext)
            return jsonObjectToMap(JSONObject(String(plain, Charsets.UTF_8)))
        } catch (_: Throwable) {
            throw StremioBackupException("Incorrect password or damaged addon backup.")
        }
    }
}

internal fun jsonObjectToMap(obj: JSONObject): LinkedHashMap<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        out[key] = jsonValueToKotlin(obj.opt(key))
    }
    return out
}

private fun jsonValueToKotlin(value: Any?): Any? = when (value) {
    null, JSONObject.NULL -> null
    is JSONObject -> jsonObjectToMap(value)
    is org.json.JSONArray -> {
        val list = ArrayList<Any?>(value.length())
        for (i in 0 until value.length()) {
            list.add(jsonValueToKotlin(value.opt(i)))
        }
        list
    }
    else -> value
}
