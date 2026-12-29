/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/privacy/incognito_mode.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.privacy

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Exact Kotlin port of `IncognitoMode` from
 * `lib/core/privacy/incognito_mode.dart`.
 *
 * Global "pause recording me" switch. While on, the app stops writing anything
 * that tracks you: search history, watch history, resume positions, tracker
 * auto-scrobble, and Discord presence. Explicit actions you take yourself
 * (e.g. editing a tracker list by hand) are unaffected.
 *
 * [notifier] drives the top-bar indicator; [on] is a fast synchronous read for
 * the one-line guards at each recording site. Persisted, so it survives a
 * restart until you turn it off.
 */
object IncognitoMode {
    const val BOX_NAME = "privacy_prefs"
    private const val KEY = "incognito"

    private val _notifier = MutableStateFlow(false)
    val notifier: StateFlow<Boolean> = _notifier.asStateFlow()

    val on: Boolean
        get() = _notifier.value

    suspend fun init() {
        val box = if (isBoxOpen(BOX_NAME)) {
            openBoxSafelyBlocking(BOX_NAME)
        } else {
            openBoxSafely(BOX_NAME)
        }
        _notifier.value = (box[KEY] as? Boolean) ?: false
    }

    suspend fun set(value: Boolean) {
        if (value == _notifier.value) return
        _notifier.value = value
        val box = if (isBoxOpen(BOX_NAME)) {
            openBoxSafelyBlocking(BOX_NAME)
        } else {
            openBoxSafely(BOX_NAME)
        }
        box.put(KEY, value)
    }
}
