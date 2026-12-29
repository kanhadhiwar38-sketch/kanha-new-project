/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/zmode_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class StreamKind {
    ANIME,
    MOVIE,
    ;

    val wireName: String get() = name.lowercase(Locale.ROOT)
}

object ZModePrefs {
    const val BOX_NAME: String = "zmode_prefs"
    private const val K_ENABLED = "enabled"
    private const val K_STREAM_KIND = "streamKind"

    @Volatile
    private var box: SafeBox? = null

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    suspend fun init() {
        applyBox(openBoxSafely(BOX_NAME))
    }

    fun initBlocking() {
        applyBox(openBoxSafelyBlocking(BOX_NAME))
    }

    private fun applyBox(opened: SafeBox) {
        box = opened
        if (opened[K_ENABLED] == false) {
            opened.delete(K_ENABLED)
            _revision.value++
        }
    }

    val enabled: Boolean
        get() = (box?.get(K_ENABLED) as? Boolean) ?: true

    fun setEnabled(value: Boolean) {
        if (value == enabled) return
        box?.put(K_ENABLED, value)
        _revision.value++
    }

    val streamKind: StreamKind
        get() = if (box?.getString(K_STREAM_KIND) == StreamKind.MOVIE.wireName) {
            StreamKind.MOVIE
        } else {
            StreamKind.ANIME
        }

    fun setStreamKind(kind: StreamKind) {
        if (kind == streamKind) return
        box?.put(K_STREAM_KIND, kind.wireName)
        _revision.value++
    }
}
