/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/tracker_switch_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Remembers which list the My List screen was last switched to (own list vs
 * a tracker), so the tracker switcher re-opens where the viewer left it.
 */
object TrackerSwitchPrefs {
    const val BOX_NAME = "tracker_switch_prefs"
    private const val KEY = "lastTracker"

    suspend fun init() {
        if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
    }

    private val boxOrNull: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    /** Display name of the last-picked tracker, or null for the own list. */
    fun lastTracker(): String? = boxOrNull?.get(KEY) as? String

    fun saveLastTracker(displayName: String?) {
        val box = boxOrNull ?: return
        try {
            if (displayName == null) {
                box.delete(KEY)
            } else {
                box.put(KEY, displayName)
            }
        } catch (_: Throwable) {
            // Remembering the view is optional; selecting a list must still work.
        }
    }
}
