/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_scope.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.hive.hiveKey

const val kDefaultProfileId: String = "default"
const val kGuestProfileId: String = "__device_guest__"

fun profileScopePrefix(profileId: String): String =
    "p:${hiveKey(profileId, maxBytes = 96)}::"

fun profileScopedKey(profileId: String, legacyKey: String): String {
    if (profileId == kDefaultProfileId) return legacyKey
    val prefix = profileScopePrefix(profileId)
    val prefixBytes = prefix.toByteArray(Charsets.UTF_8).size
    return "$prefix${hiveKey(legacyKey, maxBytes = 255 - prefixBytes)}"
}

fun profileOwnsKey(key: Any?, profileId: String): Boolean {
    if (key !is String) return false
    if (profileId == kDefaultProfileId) return !key.startsWith("p:")
    return key.startsWith(profileScopePrefix(profileId))
}
