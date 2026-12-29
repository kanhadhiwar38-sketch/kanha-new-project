/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_lock_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Biometric prompt / capability delegate replacing Flutter `LocalAuthentication`.
 * Wire to `BiometricPrompt` + `FragmentActivity` when launching profile lock UI.
 */
interface ProfileBiometricsBridge {
    suspend fun canCheckBiometrics(): Boolean
    suspend fun isDeviceSupported(): Boolean
    suspend fun authenticate(localizedReason: String, biometricOnly: Boolean = true): Boolean
}

/**
 * Encrypted SharedPreferences store backed by an Android Keystore AES-256-GCM
 * key (`minSdk = 24` safe).
 */
class AndroidKeystoreProfileSecureStorage(
    context: Context,
    prefsName: String = "zangetsu_profile_lock_secure",
) : ProfileSecureStorage {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val lock = Any()

    override suspend fun read(key: String): String? = synchronized(lock) {
        val raw = prefs.getString(key, null) ?: return@synchronized null
        decrypt(raw)
    }

    override suspend fun write(key: String, value: String) {
        val encoded = encrypt(value) ?: return
        synchronized(lock) {
            prefs.edit().putString(key, encoded).apply()
        }
    }

    override suspend fun delete(key: String) {
        synchronized(lock) {
            prefs.edit().remove(key).apply()
        }
    }

    override suspend fun readAll(): Map<String, String> = synchronized(lock) {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in prefs.all) {
            if (v is String) {
                val plain = decrypt(v) ?: continue
                out[k] = plain
            }
        }
        out
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val ivB64 = iv.toByteString().base64()
        val ctB64 = ct.toByteString().base64()
        "$V1_PREFIX$ivB64:$ctB64"
    }.getOrNull()

    private fun decrypt(encoded: String): String? {
        if (!encoded.startsWith(V1_PREFIX)) return null
        val rest = encoded.removePrefix(V1_PREFIX)
        val sep = rest.indexOf(':')
        if (sep <= 0) return null
        val iv = rest.substring(0, sep).decodeBase64()?.toByteArray() ?: return null
        val ct = rest.substring(sep + 1).decodeBase64()?.toByteArray() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "zangetsu_profile_lock_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val V1_PREFIX = "v1:"
    }
}

/** In-memory secure storage fallback (used for headless unit tests). */
class InMemoryProfileSecureStorage : ProfileSecureStorage {
    private val map = ConcurrentHashMap<String, String>()
    override suspend fun read(key: String): String? = map[key]
    override suspend fun write(key: String, value: String) {
        map[key] = value
    }
    override suspend fun delete(key: String) {
        map.remove(key)
    }
    override suspend fun readAll(): Map<String, String> = LinkedHashMap(map)
}

/** Default Android biometrics probe delegating to [ProfileLockStore.biometricsHook] if wired. */
private object DefaultProfileBiometrics : ProfileBiometricsBridge {
    override suspend fun canCheckBiometrics(): Boolean =
        ProfileLockStore.biometricsHook?.canCheckBiometrics() ?: false

    override suspend fun isDeviceSupported(): Boolean =
        ProfileLockStore.biometricsHook?.isDeviceSupported()
            ?: (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)

    override suspend fun authenticate(localizedReason: String, biometricOnly: Boolean): Boolean =
        ProfileLockStore.biometricsHook?.authenticate(localizedReason, biometricOnly) ?: false
}

/**
 * Legacy local salted-SHA-256 profile lock store (`lib/core/profiles/profile_lock_store.dart`).
 * Superseded by [SyncedProfileLockStore] when signed in, which migrates legacy PINs online.
 */
open class ProfileLockStore(
    storage: ProfileSecureStorage? = null,
    private val biometrics: ProfileBiometricsBridge = DefaultProfileBiometrics,
) {
    protected val secureStorage: ProfileSecureStorage =
        storage ?: defaultStorageFactory?.invoke() ?: InMemoryProfileSecureStorage()

    private val unlocked: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val switchApprovals: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /**
     * A lock exists for this profile (secret stored), regardless of whether
     * this session already unlocked it. Read errors must block access.
     */
    open suspend fun isLocked(profileId: String): Boolean {
        val raw = secureStorage.read(keyFor(profileId)) ?: return false
        if (!STORED_LOCK_REGEX.matches(raw)) {
            throw IllegalArgumentException("Invalid profile lock")
        }
        return true
    }

    open suspend fun lockedProfileIds(ids: Iterable<String>): Set<String> = coroutineScope {
        val results = ids.map { id ->
            async {
                id to runCatching { isLocked(id) }.getOrDefault(false)
            }
        }.awaitAll()
        results.mapNotNull { (id, locked) -> if (locked) id else null }.toSet()
    }

    open fun isUnlocked(profileId: String): Boolean = unlocked.contains(profileId)
    fun markUnlocked(profileId: String) {
        unlocked.add(profileId)
    }

    fun approveSwitch(profileId: String) {
        switchApprovals.add(profileId)
    }

    fun consumeSwitchApproval(profileId: String): Boolean =
        switchApprovals.remove(profileId)

    fun clearSwitchApprovals() {
        switchApprovals.clear()
    }

    open fun lockEntry(profileId: String) {
        unlocked.remove(profileId)
    }

    open suspend fun pinLength(profileId: String): Int? = null
    open suspend fun needsLegacyPin(profileId: String): Boolean = false

    /**
     * Set (or replace) the PIN. Minimum 4 characters — enforced here so every
     * caller gets the same floor.
     */
    open suspend fun setPin(
        profileId: String,
        pin: String,
        currentPin: String? = null,
    ): Boolean {
        if (pin.length < 4) return false
        val salt = ByteArray(16).also { SECURE_RANDOM.nextBytes(it) }
        val saltHex = hex(salt)
        secureStorage.write(keyFor(profileId), "$saltHex:${hash(pin, salt)}")
        unlocked.add(profileId)
        return true
    }

    /**
     * Wrong PIN (or no lock) returns false — never throws, so the gate sheet
     * shows its error line instead of crashing on a corrupt entry.
     */
    open suspend fun verify(
        profileId: String,
        pin: String,
        localPin: String? = null,
    ): Boolean = try {
        val raw = secureStorage.read(keyFor(profileId)) ?: return false
        val sep = raw.indexOf(':')
        if (sep <= 0) return false
        val salt = unhex(raw.substring(0, sep)) ?: return false
        val ok = constantTimeEqual(hash(pin, salt), raw.substring(sep + 1))
        if (ok) unlocked.add(profileId)
        ok
    } catch (_: Throwable) {
        false
    }

    open suspend fun clear(profileId: String, pin: String? = null) {
        unlocked.remove(profileId)
        runCatching { secureStorage.delete(keyFor(profileId)) }
    }

    /** True when the device can do a biometric prompt right now. */
    suspend fun canUseBiometrics(): Boolean = try {
        biometrics.canCheckBiometrics() && biometrics.isDeviceSupported()
    } catch (_: Throwable) {
        false
    }

    open suspend fun canUnlockWithBiometrics(profileId: String): Boolean =
        canUseBiometrics()

    open suspend fun biometricEnabled(profileId: String): Boolean = false

    open suspend fun setBiometricEnabled(
        profileId: String,
        enabled: Boolean,
        pin: String? = null,
    ) {
        throw UnsupportedOperationException("Synced profile locks are required")
    }

    open suspend fun forgetDeletedProfile(owner: String, profileId: String) {}

    open fun takeRecoveryCode(profileId: String): String? = null

    open suspend fun recover(
        profileId: String,
        code: String,
        newPin: String,
        localPin: String? = null,
    ): Boolean = false

    /** One biometric attempt. False covers fail, cancel, and unavailable. */
    open suspend fun authenticateBiometric(
        reason: String,
        profileId: String? = null,
    ): Boolean = try {
        biometrics.authenticate(localizedReason = reason, biometricOnly = true)
    } catch (_: Throwable) {
        false
    }

    companion object {
        private val STORED_LOCK_REGEX = Regex("^[0-9a-f]{32}:[0-9a-f]{64}$")
        private val SECURE_RANDOM = SecureRandom()

        @Volatile
        var defaultStorageFactory: (() -> ProfileSecureStorage)? = null

        @Volatile
        var biometricsHook: ProfileBiometricsBridge? = null

        fun isValidNewPin(pin: String): Boolean =
            (pin.length == 4 || pin.length == 6) &&
                pin.all { it in '0'..'9' }

        fun keyFor(profileId: String): String = "profile_lock_$profileId"

        /** SHA-256(salt + utf8(pin)), lowercase hex. */
        fun hashForTest(pin: String, salt: ByteArray): String = hash(pin, salt)

        internal fun hash(pin: String, salt: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(salt)
            digest.update(pin.toByteArray(Charsets.UTF_8))
            return hex(digest.digest())
        }

        internal fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
            for (b in bytes) {
                append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
            }
        }

        internal fun unhex(hex: String): ByteArray? {
            if (hex.length % 2 != 0) return null
            return try {
                ByteArray(hex.length / 2) { i ->
                    hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
            } catch (_: Throwable) {
                null
            }
        }

        internal fun constantTimeEqual(a: String, b: String): Boolean {
            if (a.length != b.length) return false
            var diff = 0
            for (i in a.indices) {
                diff = diff or (a[i].code xor b[i].code)
            }
            return diff == 0
        }
    }
}
