/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/notify/home_in_app_messaging.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.notify

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.di.InjectorAppMode
import com.example.core.di.detectIsAndroidTv
import com.example.core.di.sl
import com.example.core.logging.AppLogger
import kotlinx.coroutines.launch

/**
 * Bridge for Firebase In-App Messaging campaign suppression & triggers on
 * phones and tablets (explicitly disabled on Android TV).
 */
interface InAppMessagingBridge {
    suspend fun setHomeVisible(visible: Boolean, eventName: String)
}

object InAppMessagingHooks {
    @Volatile
    var bridge: InAppMessagingBridge? = null
}

object HomeInAppMessagingController {
    const val EVENT = "home_ready"

    suspend fun suppressAtStartup() {
        setHomeVisible(false)
    }

    suspend fun setHomeVisible(visible: Boolean) {
        if (sl.getOrNull<InjectorAppMode>()?.isTv == true) return
        val ctx = sl.getOrNull<Context>()
        if (ctx != null && detectIsAndroidTv(ctx)) return
        try {
            InAppMessagingHooks.bridge?.setHomeVisible(visible, EVENT)
        } catch (t: Throwable) {
            AppLogger.instance.log("[in-app-messaging] ${t.message}")
        }
    }
}

/**
 * Exact Compose port of `HomeInAppMessaging` from
 * `lib/core/notify/home_in_app_messaging.dart`.
 */
@Composable
fun HomeInAppMessaging(
    selected: Boolean,
    isCurrentRoute: Boolean = true,
    setHomeVisible: suspend (Boolean) -> Unit = HomeInAppMessagingController::setHomeVisible,
    content: @Composable () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var lifecycleState by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            lifecycleState = lifecycleOwner.lifecycle.currentState
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var wasVisible by remember { mutableStateOf(false) }
    val visible = selected &&
        isCurrentRoute &&
        (lifecycleState.isAtLeast(Lifecycle.State.RESUMED) ||
            (wasVisible && lifecycleState.isAtLeast(Lifecycle.State.STARTED)))

    LaunchedEffect(visible) {
        if (visible != wasVisible) {
            wasVisible = visible
            setHomeVisible(visible)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (wasVisible) {
                scope.launch { setHomeVisible(false) }
            }
        }
    }

    content()
}
