/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/theme/theme_repaint_observer.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Contract representing a live screen/route that can repaint when mutable
 * theme colors change (Kotlin equivalent of Flutter's `ModalRoute.changedExternalState()`).
 */
interface ThemeRepaintableRoute {
    fun onThemeChanged()
}

/**
 * Exact Kotlin port of `lib/core/theme/theme_repaint_observer.dart`.
 *
 * Notifies every live route when [ThemeController.revision] changes so pushed
 * screens reading [AppColors.bg] / [AppColors.surface] directly repaint
 * immediately instead of waiting for a pop or restart.
 */
class ThemeRepaintObserver(
    scope: CoroutineScope? = null,
) {
    private val ownsScope = scope == null
    private val observerScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val routes = mutableListOf<ThemeRepaintableRoute>()
    private val observationJob: Job

    init {
        observationJob = ThemeController.revision
            .onEach { repaint() }
            .launchIn(observerScope)
    }

    /** Triggers [ThemeRepaintableRoute.onThemeChanged] on a snapshot of live routes. */
    fun repaint() {
        for (route in routes.toList()) {
            route.onThemeChanged()
        }
    }

    fun didPush(route: Any?, previousRoute: Any? = null) {
        if (route is ThemeRepaintableRoute) {
            routes.add(route)
        }
    }

    fun didPop(route: Any?, previousRoute: Any? = null) {
        remove(route)
    }

    fun didRemove(route: Any?, previousRoute: Any? = null) {
        remove(route)
    }

    fun didReplace(newRoute: Any? = null, oldRoute: Any? = null) {
        if (oldRoute != null) remove(oldRoute)
        if (newRoute is ThemeRepaintableRoute && !routes.contains(newRoute)) {
            routes.add(newRoute)
        }
    }

    private fun remove(route: Any?) {
        if (route is ThemeRepaintableRoute) {
            routes.remove(route)
        }
    }

    /** Stops observing [ThemeController.revision] and clears tracked routes. */
    fun dispose() {
        observationJob.cancel()
        routes.clear()
        if (ownsScope) {
            observerScope.cancel()
        }
    }

    /** Number of currently tracked live routes (useful for unit tests). */
    val activeRouteCount: Int
        get() = routes.size
}

/**
 * CompositionLocal carrying the combined theme + font revision counter so
 * Jetpack Compose destinations automatically recompose when mutable colors or
 * the selected font family change.
 */
val LocalThemeRevision = compositionLocalOf { 0 }

@Composable
fun rememberCombinedThemeRevision(): Int {
    val themeRev by ThemeController.revision.collectAsStateWithLifecycle()
    val fontRev by AppFontPrefs.revision.collectAsStateWithLifecycle()
    return themeRev + fontRev
}

@Composable
fun ProvideThemeRevision(content: @Composable () -> Unit) {
    val revision = rememberCombinedThemeRevision()
    CompositionLocalProvider(LocalThemeRevision provides revision) {
        content()
    }
}
