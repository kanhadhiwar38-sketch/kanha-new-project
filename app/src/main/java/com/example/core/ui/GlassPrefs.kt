/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/glass_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the top bar behaves while a page scrolls. */
enum class BarMode {
    /** Slides away on scroll down, comes back on scroll up. */
    FLOATING,

    /** Always stays at the top. */
    PINNED,

    /** Scrolls away with the page and only comes back at the very top. */
    STICKY,
}

/**
 * Look settings for the mobile top bars and buttons (the navbar has its own
 * settings and is not touched here).
 */
object GlassPrefs {
    const val BOX_NAME = "ui_prefs"
    private const val GLASS_KEY = "glassBars"
    private const val FLOATING_KEY = "floatingBar"
    private const val BAR_KEY = "barMode"

    @Volatile
    var glass: Boolean = false
        private set

    @Volatile
    var barMode: BarMode = BarMode.FLOATING
        private set

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private suspend fun open(): SafeBox = if (isBoxOpen(BOX_NAME)) {
        openBoxSafelyBlocking(BOX_NAME)
    } else {
        openBoxSafely(BOX_NAME)
    }

    suspend fun init() {
        val box = open()
        glass = (box[GLASS_KEY] as? Boolean) == true
        val saved = (box[BAR_KEY] as? Number)?.toInt()
        barMode = when {
            saved != null && saved in BarMode.entries.indices -> BarMode.entries[saved]
            (box[FLOATING_KEY] as? Boolean) == false -> BarMode.PINNED
            else -> BarMode.FLOATING
        }
    }

    suspend fun setGlass(value: Boolean) {
        glass = value
        _revision.value += 1
        open().put(GLASS_KEY, value)
    }

    suspend fun setBarMode(value: BarMode) {
        barMode = value
        _revision.value += 1
        open().put(BAR_KEY, value.ordinal)
    }
}
