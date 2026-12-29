/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_local_data.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking

private val PROFILE_DATA_BOXES = listOf(
    "resume_positions",
    "list_status",
    "list_categories",
    "read_positions",
    "watch_history",
    "my_list",
    "read_history",
    "stats_activity",
)

/**
 * Whether this phone still holds data that belongs to [profileId].
 *
 * For the default profile that means any plain (non-`p:`) key. Errs towards
 * true when a box isn't open or cannot be read.
 */
fun profileHasLocalData(profileId: String): Boolean {
    for (name in PROFILE_DATA_BOXES) {
        val keys = keysOf(name) ?: return true
        if (keys.any { profileOwnsKey(it, profileId) }) return true
    }
    return false
}

private fun keysOf(name: String): Set<String>? {
    if (!isBoxOpen(name)) return null
    return runCatching { openBoxSafelyBlocking(name).keys }.getOrNull()
}
