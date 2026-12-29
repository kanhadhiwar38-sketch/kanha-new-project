/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/detail_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Detail-screen behaviour: whether episode/chapter lists open reversed
 * (newest first). Off by default.
 */
object DetailPrefs {
    const val BOX_NAME = "ui_prefs"
    private const val REVERSE_KEY = "reverseEpisodesDefault"

    @Volatile
    var reverseEpisodesDefault: Boolean = false
        private set

    private suspend fun open(): SafeBox = if (isBoxOpen(BOX_NAME)) {
        openBoxSafelyBlocking(BOX_NAME)
    } else {
        openBoxSafely(BOX_NAME)
    }

    suspend fun init() {
        val box = open()
        reverseEpisodesDefault = (box[REVERSE_KEY] as? Boolean) == true
    }

    suspend fun setReverseEpisodesDefault(value: Boolean) {
        reverseEpisodesDefault = value
        open().put(REVERSE_KEY, value)
    }
}
