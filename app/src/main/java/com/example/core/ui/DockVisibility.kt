/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/dock_visibility.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bottom offset for an overlay positioned from the screen edge — the root
 * shell's "press back again" toast — so it floats above the dock.
 */
val K_DOCK_CLEARANCE = 104.dp

/**
 * Shared dock visibility and scroll-collapse state used by the mobile shell
 * and nested tab destinations.
 */
object DockVisibility {
    private val _dockHiddenBySection = MutableStateFlow(false)
    val dockHiddenBySection: StateFlow<Boolean> = _dockHiddenBySection.asStateFlow()

    private val _shellBackIntercepted = MutableStateFlow(false)
    val shellBackIntercepted: StateFlow<Boolean> = _shellBackIntercepted.asStateFlow()

    private val _dockCollapsedByScroll = MutableStateFlow(false)
    val dockCollapsedByScroll: StateFlow<Boolean> = _dockCollapsedByScroll.asStateFlow()

    fun setDockHiddenBySection(hidden: Boolean) {
        _dockHiddenBySection.value = hidden
    }

    fun setShellBackIntercepted(intercepted: Boolean) {
        _shellBackIntercepted.value = intercepted
    }

    fun setDockCollapsedByScroll(collapsed: Boolean) {
        _dockCollapsedByScroll.value = collapsed
    }
}

/**
 * Turns a tab's vertical scrolling into `DockVisibility.dockCollapsedByScroll`.
 * Wired once at the shell around the active tab body.
 */
object DockScrollCollapse {
    /** How far you have to keep going one way before the dock reacts (px). */
    const val THRESHOLD = 60f
    private var acc = 0f

    fun onVerticalScrollDelta(
        deltaY: Float,
        scrollOffsetPx: Float,
        enabled: Boolean = true,
    ) {
        if (!enabled) {
            acc = 0f
            DockVisibility.setDockCollapsedByScroll(false)
            return
        }
        if (deltaY == 0f) return
        if (scrollOffsetPx <= 8f) {
            acc = 0f
            DockVisibility.setDockCollapsedByScroll(false)
            return
        }
        // In Compose NestedScrollConnection, scrolling content down yields negative available.y delta
        // (finger drags up -> delta < 0 means user is scrolling further down the page).
        val d = -deltaY
        if ((d > 0f && acc < 0f) || (d < 0f && acc > 0f)) {
            acc = 0f
        }
        acc += d
        if (acc > THRESHOLD && !DockVisibility.dockCollapsedByScroll.value) {
            DockVisibility.setDockCollapsedByScroll(true)
            acc = 0f
        } else if (acc < -THRESHOLD && DockVisibility.dockCollapsedByScroll.value) {
            DockVisibility.setDockCollapsedByScroll(false)
            acc = 0f
        }
    }

    fun nestedScrollConnection(
        enabledProvider: () -> Boolean,
        isAtTopProvider: () -> Boolean = { false },
    ): NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (!enabledProvider()) {
                acc = 0f
                DockVisibility.setDockCollapsedByScroll(false)
                return Offset.Zero
            }
            if (isAtTopProvider()) {
                acc = 0f
                DockVisibility.setDockCollapsedByScroll(false)
            } else {
                onVerticalScrollDelta(
                    deltaY = available.y,
                    scrollOffsetPx = 100f,
                    enabled = true,
                )
            }
            return Offset.Zero
        }
    }

    fun reset() {
        acc = 0f
        DockVisibility.setDockCollapsedByScroll(false)
    }
}
