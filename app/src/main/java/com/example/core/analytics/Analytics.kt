/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/analytics/analytics.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.analytics

import android.util.Log
import com.example.BuildConfig

/**
 * Pluggable analytics backend matching the Firebase Analytics surface used by
 * `lib/core/analytics/analytics.dart`. Keeps calls safe when Firebase Analytics
 * is not bundled or not initialized.
 */
interface AnalyticsBackend {
    suspend fun logEvent(name: String, parameters: Map<String, Any>?)
    suspend fun logScreenView(screenName: String)
}

/**
 * Exact Kotlin port of `Analytics` from `lib/core/analytics/analytics.dart`.
 *
 * [enabled] is flipped on only after analytics initialization succeeds, so
 * every call is a safe no-op otherwise. Nothing here can crash the app or
 * block a user action.
 */
object Analytics {
    private const val TAG = "Analytics"

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var backend: AnalyticsBackend? = null

    /** Records a `screen_view` event (Compose equivalent of `FirebaseAnalyticsObserver`). */
    suspend fun logScreenView(screenName: String) {
        if (!enabled) return
        try {
            backend?.logScreenView(screenName)
        } catch (e: Throwable) {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "[analytics] logScreenView($screenName) failed: ${e.message}")
            }
        }
    }

    /** Logs a custom event (e.g. `Analytics.log("video_play", mapOf("source" to "anilist"))`). */
    suspend fun log(name: String, params: Map<String, Any>? = null) {
        if (!enabled) return
        try {
            backend?.logEvent(name, params)
        } catch (e: Throwable) {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "[analytics] logEvent($name) failed: ${e.message}")
            }
        }
    }
}
