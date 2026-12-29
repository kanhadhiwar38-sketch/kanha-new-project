/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/animation_prefs.dart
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

/** How a list/grid card enters. */
enum class ListAnimStyle(val wireName: String) {
    /** Fade in while lifting and scaling up slightly. The default. */
    RISE("rise"),

    /** Opacity only. */
    FADE("fade"),

    /** Scale up from noticeably smaller, no travel. */
    ZOOM("zoom"),
}

/**
 * List/grid entrance settings: whether cards animate in, and which way.
 */
object AnimationPrefs {
    const val BOX_NAME = "ui_prefs"
    private const val KEY = "listAnimations"
    private const val STYLE_KEY = "listAnimStyle"
    private const val FADE_REMOVALS_KEY = "fadeListRemovals"

    @Volatile
    var fadeListRemovals: Boolean = false
        private set

    private var _listAnimations: Boolean = true

    val listAnimations: Boolean
        get() = _listAnimations && !PerformancePrefs.enabled

    @Volatile
    var style: ListAnimStyle = ListAnimStyle.RISE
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
        _listAnimations = (box[KEY] as? Boolean) ?: true
        style = styleFromName(box.getString(STYLE_KEY))
        fadeListRemovals = (box[FADE_REMOVALS_KEY] as? Boolean) == true
    }

    suspend fun setListAnimations(value: Boolean) {
        _listAnimations = value
        _revision.value += 1
        open().put(KEY, value)
    }

    suspend fun setStyle(value: ListAnimStyle) {
        style = value
        _revision.value += 1
        open().put(STYLE_KEY, value.wireName)
    }

    suspend fun setFadeListRemovals(value: Boolean) {
        fadeListRemovals = value
        _revision.value += 1
        open().put(FADE_REMOVALS_KEY, value)
    }

    fun styleFromNameForTest(name: String?): ListAnimStyle = styleFromName(name)

    private fun styleFromName(name: String?): ListAnimStyle = when (name) {
        "fade" -> ListAnimStyle.FADE
        "zoom" -> ListAnimStyle.ZOOM
        else -> ListAnimStyle.RISE
    }
}
