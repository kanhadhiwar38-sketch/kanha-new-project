/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/banner_style.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One selectable Home banner. */
data class BannerStyleOption(
    val id: String,
    val label: String,
    val blurb: String,
)

/** Which banner Home draws behind the floating header. */
object BannerStyle {
    const val BOX_NAME = "app_prefs"
    private const val KEY = "homeBannerStyle"
    const val EDGE_ID = "edge"
    const val PANELS_ID = "panels"
    const val DEFAULT_ID = EDGE_ID

    val options: List<BannerStyleOption> = listOf(
        BannerStyleOption(id = EDGE_ID, label = "Edge", blurb = "Full-width artwork"),
        BannerStyleOption(id = "card", label = "Card", blurb = "Inset artwork card"),
        BannerStyleOption(id = PANELS_ID, label = "Panels", blurb = "A manga spread"),
    )

    val selectedId: String
        get() {
            if (!isBoxOpen(BOX_NAME)) return DEFAULT_ID
            val v = openBoxSafelyBlocking(BOX_NAME).getString(KEY)
            return if (v != null && options.any { it.id == v }) v else DEFAULT_ID
        }

    private val _current = MutableStateFlow(selectedId)
    val current: StateFlow<String> = _current.asStateFlow()

    fun refreshFromStore() {
        _current.value = selectedId
    }

    fun select(id: String) {
        if (options.none { it.id == id }) return
        if (!isBoxOpen(BOX_NAME)) return
        openBoxSafelyBlocking(BOX_NAME).put(KEY, id)
        _current.value = id
    }
}
