/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/discord/discord_sdk_gateway.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.discord

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Optional native Discord Social SDK bridge (replaces the Flutter MethodChannel
 * `zangetsu/discord_presence` when the proprietary native libs are linked).
 */
interface DiscordSdkNativeBridge {
    val isAvailable: Boolean
    fun setAuthFailureHandler(handler: (suspend () -> Unit)?)
    suspend fun start(applicationId: String, token: String): Boolean
    suspend fun update(activity: Map<String, Any?>, status: String): Boolean
    suspend fun clear(status: String): Boolean
    suspend fun close(): Boolean
}

object DiscordSdkHooks {
    @Volatile
    var bridge: DiscordSdkNativeBridge? = null
}

val supportsNativeDiscordPresence: Boolean
    get() = DiscordSdkHooks.bridge?.isAvailable == true

/**
 * Exact Kotlin port of `DiscordSdkGateway` from
 * `lib/core/discord/discord_sdk_gateway.dart`.
 *
 * Phone activity transport when the native Discord Social SDK is attached.
 */
class DiscordSdkGateway(
    token: String,
    onAuthFailure: (suspend () -> Unit)? = null,
) : DiscordGateway(token, onAuthFailure = onAuthFailure) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var sdkToken: String = token

    @Volatile
    private var started: Boolean = false

    @Volatile
    private var hasPending: Boolean = false

    @Volatile
    private var activity: DiscordActivity? = null

    @Volatile
    private var status: String = "online"

    override fun connect() {
        closed = false
        owner = this
        DiscordSdkHooks.bridge?.setAuthFailureHandler {
            if (!closed) onAuthFailure?.invoke()
        }
        scope.launch { startSdk() }
    }

    private suspend fun startSdk() {
        started = false
        val b = DiscordSdkHooks.bridge ?: return
        val ok = runCatching {
            b.start(DiscordConfig.applicationId, sdkToken)
        }.getOrDefault(false)
        if (closed || !ok || owner !== this) return
        started = true
        if (hasPending) sendSdk()
    }

    override fun updateToken(token: String) {
        if (closed) return
        sdkToken = if (token.startsWith("Bearer ")) token.substring(7) else token
        scope.launch { startSdk() }
    }

    override fun setPresence(activity: DiscordActivity?, status: String) {
        if (closed) return
        this.activity = activity
        this.status = status
        this.hasPending = true
        if (started) sendSdk()
    }

    private fun sendSdk() {
        if (owner !== this) return
        val b = DiscordSdkHooks.bridge ?: return
        val act = activity
        val st = status
        scope.launch {
            runCatching {
                if (act == null) {
                    b.clear(st)
                } else {
                    b.update(act.toJson(DiscordConfig.applicationId), st)
                }
            }.onFailure {
                Log.d(TAG, "[discord] SDK send failed: ${it.message}")
            }
        }
    }

    override suspend fun clearThenClose() {
        if (closed) return
        setPresence(null, status = status)
        delay(400)
        close()
    }

    override suspend fun close() {
        if (closed) return
        closed = true
        started = false
        activity = null
        if (owner !== this) return
        owner = null
        val b = DiscordSdkHooks.bridge ?: return
        b.setAuthFailureHandler(null)
        runCatching { b.close() }
    }

    companion object {
        private const val TAG = "DiscordSdkGateway"

        @Volatile
        private var owner: DiscordSdkGateway? = null
    }
}
