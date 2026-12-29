/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_lock_remote.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.supabase.PostgrestClient
import com.example.core.supabase.PostgrestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout

class ProfileLockException(
    val code: String,
    val retryAfter: Int? = null,
) : Exception("ProfileLockException($code)") {
    val userMessage: String
        get() = when (code) {
            "biometric_cancelled" -> "Fingerprint was not enabled. Try again or cancel."
            "invalid_pin" -> "Choose a 4 or 6 digit PIN."
            "verification_failed" -> "Incorrect PIN or recovery code."
            "rate_limited" -> "Too many attempts. Please try again later."
            "sign_in_required" -> "Sign in to use a synced profile lock."
            "online_required" -> "Connect to the internet to check this profile’s lock."
            "offline_pin_unavailable" ->
                "Connect once and unlock this profile with its PIN to enable offline access on this device."
            "device_limit" -> "Too many fingerprint devices. Change the PIN to reset them."
            "profile_not_found" -> "This profile is no longer available."
            "profile_locked" -> "Unlock every locked profile before accessing a full backup."
            "backup_other_account" ->
                "This device has profile data from another account. A full backup cannot verify that account’s locks."
            else -> "Could not check the profile lock. Please try again."
        }

    override fun toString(): String = "ProfileLockException($code)"
}

interface ProfileLockRemote {
    suspend fun request(
        action: String,
        profileId: String? = null,
        pin: String? = null,
        newPin: String? = null,
        secret: String? = null,
    ): Map<String, Any?>
}

class PostgrestProfileLockRemote(
    private val client: PostgrestClient,
    private val accessToken: () -> String?,
) : ProfileLockRemote {
    override suspend fun request(
        action: String,
        profileId: String?,
        pin: String?,
        newPin: String?,
        secret: String?,
    ): Map<String, Any?> {
        val token = accessToken()
        if (token.isNullOrEmpty()) {
            throw ProfileLockException("sign_in_required")
        }
        val result: Any? = try {
            withTimeout(15_000L) {
                client.setAuth(token).rpc(
                    "profile_lock",
                    linkedMapOf<String, Any?>(
                        "p_action" to action,
                        "p_profile_id" to profileId,
                        "p_pin" to pin,
                        "p_new_pin" to newPin,
                        "p_secret" to secret,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (error: PostgrestException) {
            when (error.code) {
                "PT403" -> throw ProfileLockException("profile_locked")
                "PGRST301", "PGRST303" -> throw ProfileLockException("sign_in_required")
                else -> throw ProfileLockException("online_required")
            }
        } catch (_: Throwable) {
            // Never include RPC parameters or HTTP bodies in errors: they contain credentials.
            throw ProfileLockException("online_required")
        }

        val rawMap = result as? Map<*, *> ?: throw ProfileLockException("invalid_response")
        val response = LinkedHashMap<String, Any?>(rawMap.size)
        for ((k, v) in rawMap) {
            if (k != null) response[k.toString()] = v
        }
        if (response["ok"] != true) {
            throw ProfileLockException(
                code = response["error"] as? String ?: "invalid_response",
                retryAfter = (response["retry_after"] as? Number)?.toInt(),
            )
        }
        return response
    }
}
