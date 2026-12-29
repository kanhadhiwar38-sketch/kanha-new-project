/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/torrent/torrent_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.torrent

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Persists torrent behavior prefs. `allowMobileData` defaults to `false` so
 * torrents only run on Wi-Fi unless explicitly allowed.
 */
class TorrentPrefs(
    private val boxProvider: (() -> SafeBox)? = null,
) {
    private val box: SafeBox
        get() = boxProvider?.invoke() ?: openBoxSafelyBlocking(BOX_NAME)

    val allowMobileData: Boolean
        get() = box.get(KEY_ALLOW_MOBILE_DATA) as? Boolean ?: false

    fun setAllowMobileData(value: Boolean) {
        box.put(KEY_ALLOW_MOBILE_DATA, value)
    }

    companion object {
        const val BOX_NAME = "torrent_prefs"
        private const val KEY_ALLOW_MOBILE_DATA = "allowMobileData"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
