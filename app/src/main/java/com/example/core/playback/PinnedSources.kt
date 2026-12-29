/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/pinned_sources.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Source IDs the user pinned to the top of the source picker. Device-local,
 * order preserved (newest pin last). [notifier] lets the picker rebuild live.
 */
object PinnedSources {
    const val BOX_NAME = "pinned_sources"
    private const val KEY = "ids"

    private val _notifier = MutableStateFlow<List<String>>(emptyList())
    val notifier: StateFlow<List<String>> = _notifier.asStateFlow()

    suspend fun init() {
        val box = if (isBoxOpen(BOX_NAME)) {
            openBoxSafelyBlocking(BOX_NAME)
        } else {
            openBoxSafely(BOX_NAME)
        }
        val raw = box[KEY]
        _notifier.value = if (raw is List<*>) {
            raw.map { "$it" }.filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
    }

    fun isPinned(id: String): Boolean = _notifier.value.contains(id)

    suspend fun toggle(id: String) {
        val list = _notifier.value.toMutableList()
        if (!list.remove(id)) list.add(id)
        _notifier.value = list.toList()
        val box = if (isBoxOpen(BOX_NAME)) {
            openBoxSafelyBlocking(BOX_NAME)
        } else {
            openBoxSafely(BOX_NAME)
        }
        box.put(KEY, list.toList())
    }
}
