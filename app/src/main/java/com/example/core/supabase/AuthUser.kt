/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/supabase/auth_user.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.supabase

/**
 * App-owned auth user model — decoupled from the Supabase transport types so
 * the rest of the app (ViewModels, cache) only depends on [AuthUser].
 */
data class AuthUser(
    val id: String,
    val name: String,
    val email: String,
    val avatarPath: String? = null,
) {
    val displayName: String
        get() = name.ifEmpty { email }

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "name" to name,
        "email" to email,
        "avatarPath" to avatarPath,
    )

    companion object {
        fun fromJson(json: Map<*, *>): AuthUser = AuthUser(
            id = json["id"] as String,
            name = json["name"] as String,
            email = json["email"] as String,
            avatarPath = json["avatarPath"] as? String,
        )

        /**
         * Build from a [SupabaseUser] + its `profiles` row (may be null if the
         * row hasn't been created/synced yet).
         */
        fun fromSupabase(u: SupabaseUser, profile: Map<String, Any?>?): AuthUser {
            val name = (profile?.get("display_name") as? String)
                ?: (u.userMetadata["name"] as? String)
                ?: ""
            return AuthUser(
                id = u.id,
                name = name,
                email = u.email ?: "",
                avatarPath = profile?.get("avatar_path") as? String,
            )
        }
    }
}
