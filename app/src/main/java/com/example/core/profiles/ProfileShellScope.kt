/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_shell_scope.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Scope carrying whether profile shell content / tabs should be deferred
 * while a profile gate is active (`lib/core/profiles/profile_shell_scope.dart`).
 */
@Immutable
data class ProfileShellScopeData(
    val deferContent: Boolean = false,
    val deferTabs: Boolean = false,
)

val LocalProfileShellScope = staticCompositionLocalOf { ProfileShellScopeData() }

object ProfileShellScope {
    @Composable
    @ReadOnlyComposable
    fun shouldDeferContent(): Boolean = LocalProfileShellScope.current.deferContent

    @Composable
    @ReadOnlyComposable
    fun shouldDeferTabs(): Boolean = LocalProfileShellScope.current.deferTabs
}

@Composable
fun ProfileShellScope(
    deferContent: Boolean,
    deferTabs: Boolean = false,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalProfileShellScope provides ProfileShellScopeData(
            deferContent = deferContent,
            deferTabs = deferTabs,
        ),
        content = content,
    )
}
