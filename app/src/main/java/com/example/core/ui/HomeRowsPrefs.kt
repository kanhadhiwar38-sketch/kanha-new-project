/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/home_rows_prefs.dart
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

/**
 * Saved home-screen row arrangements, per layout.
 */
object HomeRowsPrefs {
    const val BOX_NAME = "home_rows_prefs"

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    suspend fun init() {
        if (!isBoxOpen(BOX_NAME)) {
            openBoxSafely(BOX_NAME)
        }
    }

    private val boxOrNull: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    fun savedFor(layoutKey: String): List<String>? {
        val raw = boxOrNull?.get(layoutKey) as? List<*> ?: return null
        return raw.mapNotNull { it?.toString() }
    }

    fun save(layoutKey: String, entries: List<String>) {
        val box = boxOrNull ?: return
        box.put(layoutKey, entries)
        _revision.value += 1
    }

    fun resetFor(layoutKey: String) {
        val box = boxOrNull ?: return
        box.delete(layoutKey)
        _revision.value += 1
    }
}
