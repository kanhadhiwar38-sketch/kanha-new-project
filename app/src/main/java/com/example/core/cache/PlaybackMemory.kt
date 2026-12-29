/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/cache/playback_memory.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.cache

import android.content.Context

/**
 * Exact Kotlin port of `PlaybackMemory` from
 * `lib/core/cache/playback_memory.dart`.
 *
 * Frees picture memory when a video starts, on iPhone only. iOS ends apps
 * that use too much RAM, and nobody is looking at posters during playback;
 * they reload from the disk cache when the user comes back.
 *
 * Android and iPad are left alone on purpose — kept here as a faithful no-op
 * on Android for call-site parity and test coverage.
 */
object PlaybackMemory {
    /** Optional hook for clearing unused in-memory image entries (Coil). */
    var onTrimMemoryCache: (() -> Unit)? = null

    /** True for an iPhone-sized iOS screen. [shortestSide] is in dp / logical px. */
    fun shouldTrim(isIOS: Boolean, shortestSide: Double): Boolean =
        isIOS && shortestSide < 600.0

    /**
     * Intentionally a no-op on Android (`isIOS = false`), matching upstream
     * `playback_memory.dart`.
     */
    fun trimForPlayback(context: Context) {
        val shortestSide = context.resources.configuration.smallestScreenWidthDp.toDouble()
        if (!shouldTrim(isIOS = false, shortestSide = shortestSide)) {
            return
        }
        onTrimMemoryCache?.invoke()
    }
}
