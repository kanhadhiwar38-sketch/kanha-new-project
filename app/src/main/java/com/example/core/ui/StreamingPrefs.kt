/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/streaming_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.zmode.ZModeUiHooks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * `watch_region` codes TMDB accepts, common markets first.
 */
val K_STREAMING_REGIONS: List<String> = listOf(
    "IN", "US", "GB", "CA", "AU", "DE", "FR", "ES", "IT", "BR",
    "MX", "JP", "KR", "SG", "AE", "ZA", "NL", "SE", "PL", "ID",
)

/**
 * Which country's streaming catalogue to show.
 */
object StreamingPrefs {
    const val BOX_NAME = "streaming_prefs"
    private const val REGION_KEY = "region"
    private val regionRegex = Regex("^[A-Za-z]{2}$")

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    var deviceRegion: () -> String = ::defaultDeviceRegion

    fun resetDeviceRegionForTest() {
        deviceRegion = ::defaultDeviceRegion
    }

    private fun defaultDeviceRegion(): String {
        val c = Locale.getDefault().country
        return if (isValid(c)) c.uppercase(Locale.US) else "US"
    }

    private fun isValid(v: String?): Boolean =
        v != null && v.length == 2 && regionRegex.matches(v)

    suspend fun init() {
        if (!isBoxOpen(BOX_NAME)) {
            openBoxSafely(BOX_NAME)
        }
        ZModeUiHooks.streamingRegion = { region }
    }

    private val boxOrNull: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    val region: String
        get() {
            val v = boxOrNull?.getString(REGION_KEY)
            return if (isValid(v)) v!!.uppercase(Locale.US) else deviceRegion()
        }

    fun setRegion(r: String) {
        val box = boxOrNull ?: return
        if (!isValid(r)) return
        box.put(REGION_KEY, r.uppercase(Locale.US))
        _revision.value += 1
    }
}
