/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/offline_profile_pin.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted key-value backend shared by [ProfileLockStore], [SyncedProfileLockStore],
 * and [OfflineProfilePin].
 */
interface ProfileSecureStorage {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
    suspend fun delete(key: String)
    suspend fun readAll(): Map<String, String>
}

/**
 * Device-only verification of a PIN previously accepted by the sync server
 * (`lib/core/profiles/offline_profile_pin.dart`).
 */
class OfflineProfilePin(
    private val storage: ProfileSecureStorage,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val keyMutexes = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(key: String): Mutex =
        keyMutexes.getOrPut(key) { Mutex() }

    suspend fun save(key: String, pin: String, version: Int) {
        val cached: MutableMap<String, Any?>? = try {
            read(key)?.toMutableMap()
        } catch (_: IllegalArgumentException) {
            // A successful online unlock can restore a malformed cache.
            null
        }

        if (cached != null && (cached["version"] as? Number)?.toInt() == version) {
            cached["length"] = pin.length
            cached["attempts"] = 0
            cached["retry_at"] = 0L
            write(key, cached)
            return
        }

        val salt = ByteArray(16).also { SECURE_RANDOM.nextBytes(it) }
        val hash = derive(pin, salt)
        write(
            key,
            linkedMapOf(
                "salt" to salt.toByteString().base64(),
                "hash" to hash.toByteString().base64(),
                "version" to version,
                "length" to pin.length,
                "attempts" to 0,
            ),
        )
    }

    suspend fun pinLength(key: String, version: Int): Int? {
        val value = read(key) ?: return null
        val storedVersion = (value["version"] as? Number)?.toInt()
        val length = (value["length"] as? Number)?.toInt()
        return if (storedVersion == version && (length == 4 || length == 6)) length else null
    }

    suspend fun hasVersion(key: String, version: Int): Boolean = try {
        (read(key)?.get("version") as? Number)?.toInt() == version
    } catch (_: IllegalArgumentException) {
        false
    }

    suspend fun verify(key: String, pin: String, version: Int): Boolean =
        mutexFor(key).withLock {
            verifyLocked(key, pin, version)
        }

    private suspend fun verifyLocked(key: String, pin: String, version: Int): Boolean {
        val value = read(key)
        if (value == null || (value["version"] as? Number)?.toInt() != version) {
            throw ProfileLockException("offline_pin_unavailable")
        }
        val retryAt = (value["retry_at"] as? Number)?.toLong() ?: 0L
        val now = clock()
        if (retryAt > now) {
            val retryAfterSec = kotlin.math.ceil((retryAt - now) / 1000.0).toInt()
            throw ProfileLockException("rate_limited", retryAfter = retryAfterSec)
        }

        val expected = (value["hash"] as String).decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid offline profile lock")
        val salt = (value["salt"] as String).decodeBase64()?.toByteArray()
            ?: throw IllegalArgumentException("Invalid offline profile lock")
        val actual = derive(pin, salt)

        var diff = actual.size xor expected.size
        val len = minOf(actual.size, expected.size)
        for (i in 0 until len) {
            diff = diff or (actual[i].toInt() xor expected[i].toInt())
        }
        val valid = diff == 0
        val prevAttempts = (value["attempts"] as Number).toInt()
        val attempts = if (valid) 0 else prevAttempts + 1

        val updated = LinkedHashMap<String, Any?>(value)
        if (valid && FOUR_OR_SIX_DIGITS.matches(pin)) {
            updated["length"] = pin.length
        }
        updated["attempts"] = attempts
        updated["retry_at"] = if (attempts >= 5) now + 300_000L else 0L
        write(key, updated)
        return valid
    }

    suspend fun delete(key: String) = storage.delete(key)

    private suspend fun read(key: String): Map<String, Any?>? {
        val raw = storage.read(key) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrElse {
            throw IllegalArgumentException("Invalid offline profile lock", it)
        }
        val rawVersion = obj.opt("version")
        val rawSalt = obj.opt("salt")
        val rawHash = obj.opt("hash")
        val rawAttempts = obj.opt("attempts")
        val rawRetryAt = if (obj.has("retry_at") && !obj.isNull("retry_at")) obj.opt("retry_at") else null

        if (rawVersion !is Int && rawVersion !is Long) {
            throw IllegalArgumentException("Invalid offline profile lock")
        }
        if (rawSalt !is String || rawHash !is String) {
            throw IllegalArgumentException("Invalid offline profile lock")
        }
        if (rawAttempts !is Int && rawAttempts !is Long) {
            throw IllegalArgumentException("Invalid offline profile lock")
        }
        val attempts = (rawAttempts as Number).toInt()
        if (attempts < 0) {
            throw IllegalArgumentException("Invalid offline profile lock")
        }
        if (rawRetryAt != null && rawRetryAt !is Int && rawRetryAt !is Long) {
            throw IllegalArgumentException("Invalid offline profile lock")
        }
        val saltBytes = rawSalt.decodeBase64()?.toByteArray()
        val hashBytes = rawHash.decodeBase64()?.toByteArray()
        if (saltBytes == null || saltBytes.size != 16 || hashBytes == null || hashBytes.size != 32) {
            throw IllegalArgumentException("Invalid offline profile lock")
        }

        val out = LinkedHashMap<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.opt(k)
            out[k] = if (v === JSONObject.NULL) null else v
        }
        return out
    }

    private suspend fun write(key: String, value: Map<String, Any?>) {
        val obj = JSONObject()
        for ((k, v) in value) {
            obj.put(k, v ?: JSONObject.NULL)
        }
        storage.write(key, obj.toString())
    }

    companion object {
        private const val ITERATIONS = 100_000
        private val FOUR_OR_SIX_DIGITS = Regex("^(?:[0-9]{4}|[0-9]{6})$")
        private val SECURE_RANDOM = SecureRandom()

        /**
         * RFC 8018 PBKDF2-HMAC-SHA256 (32-byte key, 100k iterations) implemented
         * directly over `HmacSHA256` so it executes identically on API 24+.
         */
        suspend fun derive(pin: String, salt: ByteArray): ByteArray = withContext(Dispatchers.Default) {
            pbkdf2HmacSha256(
                password = pin.toByteArray(Charsets.UTF_8),
                salt = salt,
                iterations = ITERATIONS,
                dkLen = 32,
            )
        }

        internal fun pbkdf2HmacSha256(
            password: ByteArray,
            salt: ByteArray,
            iterations: Int,
            dkLen: Int,
        ): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(password, "HmacSHA256"))
            val hLen = mac.macLength
            val blockCount = (dkLen + hLen - 1) / hLen
            val output = ByteArray(blockCount * hLen)
            val blockIndex = ByteArray(4)

            for (i in 1..blockCount) {
                blockIndex[0] = (i ushr 24).toByte()
                blockIndex[1] = (i ushr 16).toByte()
                blockIndex[2] = (i ushr 8).toByte()
                blockIndex[3] = i.toByte()

                mac.reset()
                mac.update(salt)
                mac.update(blockIndex)
                var u = mac.doFinal()
                val t = u.copyOf()

                for (c in 2..iterations) {
                    mac.reset()
                    u = mac.doFinal(u)
                    for (j in 0 until hLen) {
                        t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                    }
                }
                System.arraycopy(t, 0, output, (i - 1) * hLen, hLen)
            }
            return if (output.size == dkLen) output else output.copyOf(dkLen)
        }
    }
}
