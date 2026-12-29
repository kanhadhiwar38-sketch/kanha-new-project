/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/volume_keys.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

/**
 * Hardware volume keys as page-turn buttons.
 *
 * Android routes hardware volume keys through the window before Compose views,
 * so the hosting `Activity` intercepts them in `dispatchKeyEvent` and forwards
 * events here via [onHardwareVolumeKey].
 *
 * Enabling this takes the volume rocker away from the system while active, so:
 * - it is off unless the reader turns it on,
 * - the reader turns it off on dispose, and
 * - `MainActivity.onPause` calls [disable] so backgrounding the app never
 *   leaves a device with a stuck volume rocker.
 */
object VolumeKeys {
    @Volatile
    private var onKey: ((up: Boolean) -> Unit)? = null

    @Volatile
    var isEnabled: Boolean = false
        private set

    /** Optional hook notified when intercept state changes (for Activity binding). */
    @Volatile
    var onEnabledChanged: ((Boolean) -> Unit)? = null

    /**
     * Starts routing volume keys to [listener]. Safe to call when already
     * enabled — the last caller wins.
     */
    fun enable(listener: (up: Boolean) -> Unit) {
        onKey = listener
        isEnabled = true
        onEnabledChanged?.invoke(true)
    }

    /** Gives the volume keys back to the OS. Always call when reader closes / pauses. */
    fun disable() {
        onKey = null
        isEnabled = false
        onEnabledChanged?.invoke(false)
    }

    /**
     * Called by `MainActivity.dispatchKeyEvent` for `KEYCODE_VOLUME_UP` /
     * `KEYCODE_VOLUME_DOWN`. Returns `true` when the key was consumed.
     */
    fun onHardwareVolumeKey(up: Boolean): Boolean {
        if (!isEnabled) return false
        val listener = onKey ?: return false
        listener(up)
        return true
    }
}
