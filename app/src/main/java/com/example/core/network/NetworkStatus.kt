/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/network/network_status.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.network

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Whether the phone can really reach the internet: `true` online, `false`
 * offline, `null` not checked yet.
 *
 * Asks a host we don't control instead of trusting the OS, because wifi with
 * no route out, a captive portal and a DNS block all report "connected".
 * Probed at launch and after the app returns to the foreground. Not polled.
 */
object NetworkStatus {
    private const val TIMEOUT_MS = 4_500L

    private val _online = MutableStateFlow<Boolean?>(null)
    val online: StateFlow<Boolean?> = _online.asStateFlow()

    /** Swappable so tests need no real network. */
    @VisibleForTesting
    @Volatile
    var probe: suspend () -> Boolean = ::defaultProbe

    @VisibleForTesting
    @Volatile
    var confirmDelayMs: Long = 2_000L

    private val lock = Any()
    private var running = false
    private var again = false

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /**
     * Re-checks now. A drop after being online is confirmed once more before it
     * is believed, so a one-second blip on resume doesn't flash "offline".
     */
    suspend fun refresh() {
        // A check is already running (up to ~9 s on a dead network): run one more
        // when it ends, so a resume during it never reads a stale answer.
        synchronized(lock) {
            if (running) {
                again = true
                return
            }
            running = true
        }
        try {
            while (true) {
                synchronized(lock) {
                    again = false
                }
                var ok = probe()
                if (!ok && _online.value == true) {
                    delay(confirmDelayMs)
                    ok = probe()
                }
                _online.value = ok
                val shouldRepeat = synchronized(lock) {
                    if (again) {
                        true
                    } else {
                        running = false
                        false
                    }
                }
                if (!shouldRepeat) break
            }
        } catch (t: Throwable) {
            synchronized(lock) {
                running = false
            }
            throw t
        }
    }

    @VisibleForTesting
    fun setOnlineForTesting(value: Boolean?) {
        _online.value = value
    }

    @VisibleForTesting
    fun resetForTesting() {
        synchronized(lock) {
            running = false
            again = false
        }
        _online.value = null
        probe = ::defaultProbe
        confirmDelayMs = 2_000L
    }

    private suspend fun defaultProbe(): Boolean =
        reach("https://www.gstatic.com/generate_204") ||
            reach("https://cloudflare.com/cdn-cgi/trace")

    // Any HTTP reply means a route out. Demanding an exact status would call a
    // VPN's 403 or a filtering DNS's rewritten reply "offline" and show a false
    // "No internet" while everything works.
    private suspend fun reach(url: String): Boolean = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .get()
            .build()
        try {
            probeClient.newCall(request).execute().use { response ->
                response.body?.close()
                true
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }
    }
}
