/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_shell_tab_scope.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Tab indices and layout constants matching the TV shell navigation rail.
 */
object TvShellTab {
    const val HOME: Int = 0
    const val SEARCH: Int = 1
    const val MY_LIST: Int = 2

    /**
     * How far the shell insets its pages from the left so they clear the
     * collapsed dock (its icon strip plus a small gap).
     */
    val DOCK_INSET: Dp = 78.dp
}

/**
 * Published by the TV shell so offstage tabs can skip heavy rebuilds while Home
 * is visible.
 */
@Stable
data class TvShellTabScopeData(
    val activeIndex: Int,
    val menuOpen: State<Boolean>? = null,
)

val LocalTvShellTabScope = compositionLocalOf<TvShellTabScopeData?> { null }

@Composable
fun TvShellTabScope(
    activeIndex: Int,
    menuOpen: State<Boolean>? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalTvShellTabScope provides TvShellTabScopeData(
            activeIndex = activeIndex,
            menuOpen = menuOpen,
        ),
        content = content,
    )
}
