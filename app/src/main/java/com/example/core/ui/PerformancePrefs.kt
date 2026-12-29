/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/performance_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.theme.AppThemeTransitions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One switch for slow phones: when on, the app drops glass blur, animations,
 * and page transitions. Off by default for everyone.
 */
object PerformancePrefs {
    const val BOX_NAME = "ui_prefs"
    private const val KEY = "performanceMode"

    @Volatile
    var enabled: Boolean = false
        private set

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    init {
        AppThemeTransitions.performanceModeProvider = { enabled }
    }

    private suspend fun open(): SafeBox = if (isBoxOpen(BOX_NAME)) {
        openBoxSafelyBlocking(BOX_NAME)
    } else {
        openBoxSafely(BOX_NAME)
    }

    suspend fun init() {
        val box = open()
        enabled = (box[KEY] as? Boolean) == true
        AppThemeTransitions.performanceModeProvider = { enabled }
    }

    suspend fun setEnabled(value: Boolean) {
        enabled = value
        _revision.value += 1
        open().put(KEY, value)
    }
}
