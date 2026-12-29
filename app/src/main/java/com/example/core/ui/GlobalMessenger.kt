/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/global_messenger.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * App-wide messenger and shell-ready signal so non-UI services (e.g. the
 * AniList scrobbler or Z Mode fallback) can surface a brief toast/snackbar and
 * external deep links wait until the shell route is mounted.
 */
object GlobalMessenger {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var snackbarHostState: SnackbarHostState? = null

    @Volatile
    var overlayToastHandler: ((String) -> Unit)? = null

    private val _appShellReady = CompletableDeferred<Unit>()

    suspend fun awaitAppShellReady() {
        _appShellReady.await()
    }

    val isAppShellReady: Boolean
        get() = _appShellReady.isCompleted

    fun markAppShellReady() {
        if (!_appShellReady.isCompleted) {
            _appShellReady.complete(Unit)
        }
    }

    fun showGlobalSnack(message: String) {
        val overlayHandler = overlayToastHandler
        if (overlayHandler != null) {
            scope.launch { overlayHandler(message) }
            return
        }
        val host = snackbarHostState ?: return
        scope.launch {
            host.currentSnackbarData?.dismiss()
            host.showSnackbar(message = message, duration = SnackbarDuration.Short)
        }
    }
}
