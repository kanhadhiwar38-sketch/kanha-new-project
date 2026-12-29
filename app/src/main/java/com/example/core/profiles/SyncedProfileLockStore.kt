/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/synced_profile_lock_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.notify.NotifySync
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * The VPS authorizes cloud access. A device-only verifier permits local
 * access with the last PIN accepted here. Legacy PINs are migrated online.
 *
 * Exact Kotlin port of `lib/core/profiles/synced_profile_lock_store.dart`.
 */
class SyncedProfileLockStore(
    private val remote: ProfileLockRemote,
    private val currentUserId: () -> String?,
    storage: ProfileSecureStorage? = null,
    biometrics: ProfileBiometricsBridge? = null,
    var onGrantsChanged: ((Map<String, String>) -> Unit)? = null,
    var isolateGuestData: (suspend () -> Unit)? = null,
    var isOffline: (() -> Boolean)? = null,
    var hasLocalData: (suspend (String) -> Boolean)? = null,
) : ProfileLockStore(
    storage = storage,
    biometrics = biometrics ?: DefaultSyncedBiometrics,
) {
    private data class Grant(
        val token: String,
        val version: Int,
        val expiresMs: Long,
    )

    private val grants = ConcurrentHashMap<String, Grant>()
    private val versions = ConcurrentHashMap<String, Int>()
    private val recoveryCodes = ConcurrentHashMap<String, String>()
    private val offlineUnlocked = ConcurrentHashMap<String, Int>()
    private val offlinePins = OfflineProfilePin(secureStorage)

    @Volatile
    private var owner: String? = null

    @Volatile
    private var lockRevision: Int = 0

    private suspend fun request(
        action: String,
        profileId: String? = null,
        pin: String? = null,
        newPin: String? = null,
        secret: String? = null,
    ): Map<String, Any?> {
        val currentOwner = checkOwner()
            ?: throw ProfileLockException("sign_in_required")
        val result = try {
            remote.request(
                action = action,
                profileId = profileId,
                pin = pin,
                newPin = newPin,
                secret = secret,
            )
        } catch (e: ProfileLockException) {
            throw e
        } catch (_: Throwable) {
            throw ProfileLockException("online_required")
        }
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        return result
    }

    private fun checkOwner(): String? {
        val nextOwner = currentUserId()
        if (nextOwner != owner) {
            owner = nextOwner
            lockRevision++
            grants.clear()
            versions.clear()
            recoveryCodes.clear()
            offlineUnlocked.clear()
            super.clearSwitchApprovals()
            onGrantsChanged?.invoke(emptyMap())
        }
        return nextOwner
    }

    private fun scopedKey(kind: String, profileId: String): String {
        val currentOwner = checkOwner()
            ?: throw ProfileLockException("sign_in_required")
        return "synced_profile_${kind}_${encodeComponent(currentOwner)}_${encodeComponent(profileId)}"
    }

    val grantHeaders: Map<String, String>
        get() {
            checkOwner()
            val nowMs = System.currentTimeMillis()
            val out = LinkedHashMap<String, String>()
            for ((profileId, grant) in grants) {
                if (grant.expiresMs > nowMs && grant.version == versions[profileId]) {
                    out[profileId] = grant.token
                }
            }
            return out
        }

    private suspend fun readJsonMap(key: String): Map<String, Any?>? {
        val raw = secureStorage.read(key) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrElse {
            throw IllegalArgumentException("Invalid profile lock status", it)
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

    private suspend fun writeJsonMap(key: String, value: Map<String, Any?>) {
        val obj = JSONObject()
        for ((k, v) in value) {
            obj.put(k, v ?: JSONObject.NULL)
        }
        secureStorage.write(key, obj.toString())
    }

    private suspend fun cacheStatus(id: String, status: Map<String, Any?>) {
        val currentOwner = checkOwner()
        lockRevision++
        val statusKey = scopedKey("status", id)
        val deviceKey = scopedKey("device", id)
        val offlineKey = scopedKey("offline_pin", id)
        val locked = status["locked"] as? Boolean
            ?: throw ProfileLockException("invalid_response")
        val version = (status["version"] as? Number)?.toInt()
        if (locked && version == null) {
            throw ProfileLockException("invalid_response")
        }

        offlineUnlocked.remove(id)
        if (!locked || !offlinePins.hasVersion(offlineKey, version!!)) {
            offlinePins.delete(offlineKey)
            if (checkOwner() != currentOwner) {
                throw ProfileLockException("session_changed")
            }
        }
        if (!locked) {
            versions.remove(id)
            secureStorage.delete(deviceKey)
            if (checkOwner() != currentOwner) {
                throw ProfileLockException("session_changed")
            }
        }
        if (version != null) {
            versions[id] = version
        }
        if (!locked || grants[id]?.version != version) {
            grants.remove(id)
            onGrantsChanged?.invoke(grantHeaders)
        }

        try {
            writeJsonMap(
                statusKey,
                linkedMapOf("locked" to locked, "version" to version),
            )
        } catch (t: Throwable) {
            // A failed refresh must not leave an older unlocked status trusted.
            secureStorage.delete(statusKey)
            throw t
        }
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
    }

    private suspend fun fetchStatus(id: String): Map<String, Any?> {
        val currentOwner = checkOwner()
            ?: throw ProfileLockException("sign_in_required")
        val result = request("status", profileId = id)
        cacheStatus(id, result)
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        return result
    }

    private suspend fun entryStatus(id: String): Map<String, Any?> {
        val currentOwner = checkOwner()
            ?: throw ProfileLockException("sign_in_required")
        val statusKey = scopedKey("status", id)
        if (isOffline?.invoke() == true) {
            return cachedStatus(id, currentOwner, statusKey)
        }
        return try {
            fetchStatus(id)
        } catch (error: ProfileLockException) {
            if (error.code != "online_required") throw error
            cachedStatus(id, currentOwner, statusKey)
        }
    }

    private suspend fun cachedStatus(
        id: String,
        expectedOwner: String,
        statusKey: String,
    ): Map<String, Any?> {
        val saved = readJsonMap(statusKey)
        if (checkOwner() != expectedOwner) {
            throw ProfileLockException("session_changed")
        }
        if (saved == null) {
            throw ProfileLockException("offline_pin_unavailable")
        }
        val locked = saved["locked"] as? Boolean
            ?: throw ProfileLockException("invalid_response")
        val version = (saved["version"] as? Number)?.toInt()
        if (locked && version == null) {
            throw ProfileLockException("invalid_response")
        }
        if (version != null) {
            versions[id] = version
        }
        return saved
    }

    override suspend fun pinLength(profileId: String): Int? {
        val currentOwner = checkOwner()
        val version = versions[profileId]
        if (currentOwner == null || version == null) return null
        val length = offlinePins.pinLength(scopedKey("offline_pin", profileId), version)
        return if (checkOwner() == currentOwner && versions[profileId] == version) {
            length
        } else {
            null
        }
    }

    private suspend fun rememberPin(id: String, pin: String) {
        val currentOwner = checkOwner()
        val key = scopedKey("offline_pin", id)
        val version = versions[id]!!
        try {
            offlinePins.save(key, pin, version)
        } catch (t: Throwable) {
            lockEntry(id)
            throw t
        }
        if (checkOwner() != currentOwner || versions[id] != version) {
            offlinePins.delete(key)
            throw ProfileLockException("session_changed")
        }
    }

    private suspend fun verifyOffline(id: String, pin: String): Boolean {
        val currentOwner = checkOwner()
        val revision = lockRevision
        val statusKey = scopedKey("status", id)
        val pinKey = scopedKey("offline_pin", id)
        val status = readJsonMap(statusKey)
        if (checkOwner() != currentOwner || lockRevision != revision) {
            throw ProfileLockException("session_changed")
        }
        val version = (status?.get("version") as? Number)?.toInt()
        if (status?.get("locked") != true || version == null) {
            throw ProfileLockException("offline_pin_unavailable")
        }
        val valid = offlinePins.verify(pinKey, pin, version)
        if (checkOwner() != currentOwner || lockRevision != revision) {
            throw ProfileLockException("session_changed")
        }
        if (valid) {
            versions[id] = version
            offlineUnlocked[id] = version
        }
        return valid
    }

    override suspend fun isLocked(profileId: String): Boolean {
        if (checkOwner() == null) {
            val saved = secureStorage.readAll()
            if (checkOwner() != null) {
                throw ProfileLockException("session_changed")
            }
            var protectedData = saved.containsKey(ProfileLockStore.keyFor(profileId))
            val encodedIdSuffix = "_${encodeComponent(profileId)}"
            for ((k, v) in saved) {
                if (k.startsWith("synced_profile_status_") && k.endsWith(encodedIdSuffix)) {
                    val locked = runCatching {
                        val obj = JSONObject(v)
                        obj.opt("locked") != false
                    }.getOrDefault(true)
                    if (locked) {
                        protectedData = true
                    }
                }
            }
            if (protectedData) {
                val isolate = isolateGuestData
                    ?: throw ProfileLockException("sign_in_required")
                isolate.invoke()
                if (checkOwner() != null) {
                    throw ProfileLockException("session_changed")
                }
            }
            return false
        }
        val status = entryStatus(profileId)
        return status["locked"] == true || super.isLocked(profileId)
    }

    override suspend fun lockedProfileIds(ids: Iterable<String>): Set<String> {
        val currentOwner = checkOwner() ?: return emptySet()
        val requested = ids.toSet()
        if (requested.isEmpty()) return emptySet()
        val saved = secureStorage.readAll()
        if (checkOwner() != currentOwner) return emptySet()

        val legacy = requested.filterTo(LinkedHashSet()) { id ->
            saved.containsKey(ProfileLockStore.keyFor(id))
        }
        if (isOffline?.invoke() != true) {
            try {
                val result = request("status")
                val profiles = result["profiles"]
                if (profiles is List<*>) {
                    val out = LinkedHashSet(legacy)
                    for (entry in profiles) {
                        val m = entry as? Map<*, *> ?: continue
                        val pid = m["profile_id"] as? String ?: continue
                        if (m["locked"] == true && pid in requested) {
                            out.add(pid)
                        }
                    }
                    return out
                }
            } catch (error: ProfileLockException) {
                if (error.code != "online_required") throw error
            }
        }
        if (checkOwner() != currentOwner) return emptySet()
        val out = LinkedHashSet(legacy)
        for (id in requested) {
            if (hasCachedLockBadge(saved[scopedKey("status", id)])) {
                out.add(id)
            }
        }
        return out
    }

    private fun hasCachedLockBadge(raw: String?): Boolean {
        if (raw == null) return false
        return runCatching {
            JSONObject(raw).opt("locked") == true
        }.getOrDefault(false)
    }

    override fun isUnlocked(profileId: String): Boolean {
        val online = grantHeaders.containsKey(profileId)
        val offVersion = offlineUnlocked[profileId]
        return online || (offVersion != null && offVersion == versions[profileId])
    }

    override fun lockEntry(profileId: String) {
        checkOwner()
        lockRevision++
        grants.remove(profileId)
        offlineUnlocked.remove(profileId)
        super.lockEntry(profileId)
        onGrantsChanged?.invoke(grantHeaders)
    }

    override suspend fun needsLegacyPin(profileId: String): Boolean =
        super.isLocked(profileId) && entryStatus(profileId)["locked"] == true

    private suspend fun accept(id: String, result: Map<String, Any?>) {
        val currentOwner = checkOwner()
        cacheStatus(id, result)
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        val token = result["grant_token"] as? String
        val expiresMs = NotifySync.parseIsoMs(result["expires_at"])
        val version = (result["version"] as? Number)?.toInt()
        if (token == null ||
            !GRANT_TOKEN_REGEX.matches(token) ||
            expiresMs == null ||
            version == null ||
            expiresMs <= System.currentTimeMillis()
        ) {
            throw ProfileLockException("invalid_response")
        }
        grants[id] = Grant(token = token, version = version, expiresMs = expiresMs)
        val recovery = result["recovery_code"] as? String
        if (recovery != null) {
            recoveryCodes[id] = recovery
        }
        onGrantsChanged?.invoke(grantHeaders)
    }

    override suspend fun verify(
        profileId: String,
        pin: String,
        localPin: String?,
    ): Boolean {
        return try {
            val currentOwner = checkOwner()
            val hasLegacy = super.isLocked(profileId)
            val originalPin = if (localPin.isNullOrBlank()) pin else localPin.trim()
            if (hasLegacy && !super.verify(profileId, originalPin, null)) {
                return false
            }
            if (checkOwner() != currentOwner) {
                throw ProfileLockException("session_changed")
            }
            val result = if (hasLegacy && fetchStatus(profileId)["locked"] == false) {
                request("set", profileId = profileId, newPin = pin)
            } else {
                request("unlock", profileId = profileId, pin = pin)
            }
            if (result["locked"] == false) {
                cacheStatus(profileId, result)
                throw ProfileLockException("not_locked")
            }
            accept(profileId, result)
            rememberPin(profileId, pin)
            if (hasLegacy) super.clear(profileId, null)
            true
        } catch (error: ProfileLockException) {
            when (error.code) {
                "verification_failed" -> false
                "online_required" -> verifyOffline(profileId, pin)
                else -> throw error
            }
        } catch (_: Throwable) {
            throw ProfileLockException("online_required")
        }
    }

    override suspend fun setPin(
        profileId: String,
        pin: String,
        currentPin: String?,
    ): Boolean {
        if (!ProfileLockStore.isValidNewPin(pin)) return false
        if (checkOwner() == null) {
            throw ProfileLockException("sign_in_required")
        }
        if (super.isLocked(profileId) && !super.verify(profileId, currentPin.orEmpty(), null)) {
            throw ProfileLockException("verification_failed")
        }
        val result = request(
            action = "set",
            profileId = profileId,
            pin = currentPin,
            newPin = pin,
        )
        accept(profileId, result)
        rememberPin(profileId, pin)
        super.clear(profileId, null)
        secureStorage.delete(scopedKey("device", profileId))
        return true
    }

    override suspend fun clear(profileId: String, pin: String?) {
        if (checkOwner() == null) {
            throw ProfileLockException("sign_in_required")
        }
        request("remove", profileId = profileId, pin = pin)
        grants.remove(profileId)
        versions.remove(profileId)
        recoveryCodes.remove(profileId)
        cacheStatus(profileId, mapOf("locked" to false))
        secureStorage.delete(scopedKey("device", profileId))
        super.clear(profileId, null)
    }

    override fun takeRecoveryCode(profileId: String): String? =
        recoveryCodes.remove(profileId)

    override suspend fun recover(
        profileId: String,
        code: String,
        newPin: String,
        localPin: String?,
    ): Boolean {
        if (!ProfileLockStore.isValidNewPin(newPin)) {
            throw ProfileLockException("invalid_pin")
        }
        if (super.isLocked(profileId) && !super.verify(profileId, localPin.orEmpty(), null)) {
            throw ProfileLockException("verification_failed")
        }
        if (checkOwner() == null) {
            throw ProfileLockException("sign_in_required")
        }
        val result = request(
            action = "recover",
            profileId = profileId,
            newPin = newPin,
            secret = code.trim().lowercase(),
        )
        accept(profileId, result)
        rememberPin(profileId, newPin)
        super.clear(profileId, null)
        secureStorage.delete(scopedKey("device", profileId))
        return true
    }

    override suspend fun biometricEnabled(profileId: String): Boolean {
        if (checkOwner() == null) return false
        val device = readJsonMap(scopedKey("device", profileId)) ?: return false
        if (device["token"] !is String) return false
        val expectedVersion = versions[profileId]
        return expectedVersion == null || (device["version"] as? Number)?.toInt() == expectedVersion
    }

    override suspend fun canUnlockWithBiometrics(profileId: String): Boolean =
        !super.isLocked(profileId) &&
            biometricEnabled(profileId) &&
            canUseBiometrics()

    override suspend fun setBiometricEnabled(
        profileId: String,
        enabled: Boolean,
        pin: String?,
    ) {
        val currentOwner = checkOwner()
            ?: throw ProfileLockException("sign_in_required")
        val deviceKey = scopedKey("device", profileId)
        if (!enabled) {
            val device = readJsonMap(deviceKey)
            if (checkOwner() != currentOwner) {
                throw ProfileLockException("session_changed")
            }
            secureStorage.delete(deviceKey)
            if (checkOwner() != currentOwner) {
                throw ProfileLockException("session_changed")
            }
            val token = device?.get("token") as? String
            if (token != null) {
                runCatching {
                    request("device_remove", profileId = profileId, secret = token)
                }
            }
            return
        }

        if (!verify(profileId, pin.orEmpty())) {
            throw ProfileLockException("verification_failed")
        }
        if (!super.authenticateBiometric(
                reason = "Confirm fingerprint access for this profile",
                profileId = profileId,
            )
        ) {
            throw ProfileLockException("biometric_cancelled")
        }
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        val result = request("device_add", profileId = profileId, pin = pin)
        accept(profileId, result)
        val token = result["device_token"] as? String
        if (token == null || !GRANT_TOKEN_REGEX.matches(token)) {
            throw ProfileLockException("invalid_response")
        }
        writeJsonMap(
            deviceKey,
            linkedMapOf("token" to token, "version" to result["version"]),
        )
    }

    override suspend fun authenticateBiometric(
        reason: String,
        profileId: String?,
    ): Boolean {
        val currentOwner = checkOwner()
        if (currentOwner == null || profileId == null) return false
        val deviceKey = scopedKey("device", profileId)
        if (!canUnlockWithBiometrics(profileId)) return false
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        entryStatus(profileId)
        val revision = lockRevision
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        if (!canUnlockWithBiometrics(profileId)) return false
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        if (!super.authenticateBiometric(reason, profileId = profileId)) {
            return false
        }
        if (checkOwner() != currentOwner || lockRevision != revision) {
            throw ProfileLockException("session_changed")
        }
        val device = readJsonMap(deviceKey)
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        val result = try {
            request(
                action = "device_unlock",
                profileId = profileId,
                secret = device?.get("token") as? String,
            )
        } catch (error: ProfileLockException) {
            if (error.code != "online_required") throw error
            val pinKey = scopedKey("offline_pin", profileId)
            val version = versions[profileId]
            val available = version != null &&
                (device?.get("version") as? Number)?.toInt() == version &&
                offlinePins.hasVersion(pinKey, version)
            if (checkOwner() != currentOwner || lockRevision != revision) {
                throw ProfileLockException("session_changed")
            }
            if (!available) {
                throw ProfileLockException("offline_pin_unavailable")
            }
            offlineUnlocked[profileId] = version!!
            return true
        }
        if (checkOwner() != currentOwner) {
            throw ProfileLockException("session_changed")
        }
        accept(profileId, result)
        return true
    }

    override suspend fun forgetDeletedProfile(owner: String, profileId: String) {
        val suffix = "${encodeComponent(owner)}_${encodeComponent(profileId)}"
        secureStorage.delete("synced_profile_status_$suffix")
        secureStorage.delete("synced_profile_device_$suffix")
        secureStorage.delete("synced_profile_offline_pin_$suffix")
        if (checkOwner() == owner) {
            versions.remove(profileId)
            recoveryCodes.remove(profileId)
            lockEntry(profileId)
            super.clear(profileId, null)
        }
    }

    private suspend fun isEmptyForeignStatus(key: String): Boolean {
        val check = hasLocalData ?: return false
        val rest = key.removePrefix("synced_profile_status_")
        var splits = 0
        var idx = rest.indexOf('_')
        while (idx >= 0) {
            splits++
            val profileId = try {
                decodeComponent(rest.substring(idx + 1))
            } catch (_: Throwable) {
                return false
            }
            if (check(profileId)) return false
            idx = rest.indexOf('_', idx + 1)
        }
        return splits > 0
    }

    suspend fun requireBackupAccess() {
        val currentOwner = checkOwner()
        val saved = secureStorage.readAll()
        val prefix = if (currentOwner == null) null else scopedKey("status", "")
        for ((k, v) in saved) {
            if (k.startsWith("profile_lock_")) {
                throw ProfileLockException("profile_locked")
            }
            if (!k.startsWith("synced_profile_status_")) continue
            val obj = runCatching { JSONObject(v) }.getOrNull()
            if (obj == null || obj.opt("locked") !is Boolean) {
                throw ProfileLockException("invalid_response")
            }
            val locked = obj.getBoolean("locked")
            if (prefix == null || !k.startsWith(prefix)) {
                if (currentOwner != null && !locked) continue
                if (isEmptyForeignStatus(k)) continue
                throw ProfileLockException("backup_other_account")
            }
        }
        if (currentOwner == null) return
        val status = request("status")
        val profiles = status["profiles"] as? List<*>
            ?: throw ProfileLockException("invalid_response")
        for (raw in profiles) {
            val m = raw as? Map<*, *> ?: throw ProfileLockException("invalid_response")
            val pid = m["profile_id"] as? String ?: throw ProfileLockException("invalid_response")
            val copy = LinkedHashMap<String, Any?>(m.size)
            for ((mk, mv) in m) {
                if (mk != null) copy[mk.toString()] = mv
            }
            cacheStatus(pid, copy)
        }
        request("backup_access")
    }

    companion object {
        private val GRANT_TOKEN_REGEX = Regex("^[0-9a-f]{64}$")

        private object DefaultSyncedBiometrics : ProfileBiometricsBridge {
            override suspend fun canCheckBiometrics(): Boolean =
                ProfileLockStore.biometricsHook?.canCheckBiometrics() ?: false

            override suspend fun isDeviceSupported(): Boolean =
                ProfileLockStore.biometricsHook?.isDeviceSupported() ?: false

            override suspend fun authenticate(localizedReason: String, biometricOnly: Boolean): Boolean =
                ProfileLockStore.biometricsHook?.authenticate(localizedReason, biometricOnly) ?: false
        }

        private fun encodeComponent(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        private fun decodeComponent(value: String): String =
            URLDecoder.decode(value, "UTF-8")
    }
}
