/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/app_toast.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.zmode.ZModeUiHooks
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppToastEvent(
    val id: Long,
    val message: String,
)

/**
 * App-wide dark-pill toast state, floating above the dock via [AppToastHost]
 * with a fallback to native [Toast] when no Compose overlay host is mounted.
 */
object AppToastController {
    private var nextId = 0L
    private val _current = MutableStateFlow<AppToastEvent?>(null)
    val current: StateFlow<AppToastEvent?> = _current.asStateFlow()

    init {
        ZModeUiHooks.onToast = { message -> show(message) }
        GlobalMessenger.overlayToastHandler = { message -> show(message) }
    }

    fun show(message: String) {
        if (message.isBlank()) return
        _current.value = AppToastEvent(id = ++nextId, message = message)
    }

    fun dismiss(id: Long? = null) {
        if (id == null || _current.value?.id == id) {
            _current.value = null
        }
    }
}

fun showAppToast(context: Context?, message: String) {
    if (message.isBlank()) return
    if (GlobalMessenger.isAppShellReady) {
        AppToastController.show(message)
        return
    }
    AppToastController.show(message)
    if (context != null) {
        runCatching { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
}

@Composable
fun AppToastHost(modifier: Modifier = Modifier) {
    val event by AppToastController.current.collectAsState()

    LaunchedEffect(event?.id) {
        val active = event ?: return@LaunchedEffect
        delay(2000L)
        AppToastController.dismiss(active.id)
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = event != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val msg = event?.message.orEmpty()
            Box(
                modifier = Modifier
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        bottom = K_DOCK_CLEARANCE + navBottom,
                    )
                    .background(
                        color = Color(0xF01C1C1E),
                        shape = RoundedCornerShape(24.dp),
                    )
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .testTag("app_toast_pill"),
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
