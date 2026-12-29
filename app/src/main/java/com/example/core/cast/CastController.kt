/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/cast/cast_controller.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.cast

import android.net.Uri
import com.example.core.logging.AppLogger
import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

// ---------------------------------------------------------------------------
// Cast state
// ---------------------------------------------------------------------------

enum class CastState(val wireName: String) {
    UNAVAILABLE("unavailable"),
    AVAILABLE("available"),
    CONNECTING("connecting"),
    CONNECTED("connected"),
}

/** CAF `MediaStatus.playerState` names for shared logs. */
fun castPlayerStateName(state: Int): String = when (state) {
    1 -> "idle"
    2 -> "playing"
    3 -> "paused"
    4 -> "buffering"
    5 -> "loading"
    else -> "unknown($state)"
}

/** CAF `MediaStatus.idleReason` names for shared logs. */
fun castIdleReasonName(reason: Int): String = when (reason) {
    0 -> "none"
    1 -> "finished"
    2 -> "canceled"
    3 -> "interrupted"
    4 -> "error"
    else -> "unknown($reason)"
}

// ---------------------------------------------------------------------------
// Mime mapping
// ---------------------------------------------------------------------------

/**
 * Maps a [Subtitle] list to the payload [CastController.loadCurrent] sends
 * natively. Chromecast's Default Media Receiver only accepts WebVTT.
 */
fun castSubtitleMaps(subtitles: List<Subtitle>): List<Map<String, String>> =
    subtitles.filter { canCastSubtitle(it) }.map { s ->
        mapOf(
            "url" to s.url,
            "lang" to s.lang,
            "label" to (s.label ?: s.lang),
            "format" to "vtt",
        )
    }

/**
 * Soft-subs the Default Media Receiver can actually load. ASS/SSA are
 * rejected (`Invalid Request / 2001`); SRT is converted to VTT in the proxy.
 */
fun canCastSubtitle(s: Subtitle): Boolean {
    val format = (s.format ?: "").lowercase(Locale.ROOT)
    val parsedPath = runCatching { Uri.parse(s.url).path }.getOrNull()
    val path = (parsedPath ?: s.url).lowercase(Locale.ROOT)
    if (format == "ass" || format == "ssa") return false
    if (path.endsWith(".ass") || path.endsWith(".ssa")) return false
    return true
}

/**
 * Maps a [SourceContainer] + URL to the MIME type expected by Chromecast.
 */
fun castMimeFor(c: SourceContainer, url: String): String = when (c) {
    SourceContainer.HLS -> "application/x-mpegURL"
    SourceContainer.MP4, SourceContainer.TORRENT -> "video/mp4"
    SourceContainer.UNKNOWN -> {
        val path = runCatching { Uri.parse(url).path }.getOrNull() ?: url
        if (path.contains(".m3u8", ignoreCase = true)) "application/x-mpegURL" else "video/mp4"
    }
}

// ---------------------------------------------------------------------------
// Native bridge contract (wired by CastManager / Play Services Cast SDK)
// ---------------------------------------------------------------------------

interface CastNativeBridge {
    val events: Flow<Map<String, Any?>> get() = emptyFlow()
    suspend fun init(): Boolean
    suspend fun loadMedia(payload: Map<String, Any?>)
    suspend fun play()
    suspend fun pause()
    suspend fun seek(ms: Long)
    suspend fun stop()
    suspend fun pickDevice()
    suspend fun startDiscovery()
    suspend fun stopDiscovery()
}

object CastNativeHooks {
    @Volatile
    var bridge: CastNativeBridge? = null
}

// ---------------------------------------------------------------------------
// CastController
// ---------------------------------------------------------------------------

/**
 * Exact Kotlin port of `CastController` from
 * `lib/core/cast/cast_controller.dart`.
 *
 * Keeps the cast session state as listenable fields and serialises all calls
 * to [CastNativeHooks.bridge] without throwing.
 */
class CastController(
    private val bridgeProvider: () -> CastNativeBridge? = { CastNativeHooks.bridge },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val _stateRevision = MutableStateFlow(0)
    val stateRevision: StateFlow<Int> = _stateRevision.asStateFlow()

    @Volatile
    var castSupported: Boolean = false
        private set

    @Volatile
    var state: CastState = CastState.UNAVAILABLE
        private set

    @Volatile
    var deviceName: String? = null
        private set

    @Volatile
    var positionMs: Long = 0L
        private set

    @Volatile
    var durationMs: Long = 0L
        private set

    @Volatile
    var isPlaying: Boolean = false
        private set

    @Volatile
    var playerState: Int = 0
        private set

    @Volatile
    var idleReason: Int = 0
        private set

    @Volatile
    var loadError: String? = null
        private set

    private var eventJob: Job? = null

    fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        _stateRevision.value++
        for (l in listeners) {
            try {
                l()
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun init() {
        try {
            val bridge = bridgeProvider() ?: return
            val supported = bridge.init()
            castSupported = supported
            notifyListeners()
            if (supported) {
                eventJob?.cancel()
                eventJob = scope.launch {
                    runCatching {
                        bridge.events.collect { onEvent(it) }
                    }
                }
            }
        } catch (_: Throwable) {
            // Native side absent -> stay unavailable.
        }
    }

    private fun onEvent(map: Map<String, Any?>) {
        val prevState = state
        val prevPlayer = playerState
        val prevIdle = idleReason
        val prevError = loadError

        state = when (map["state"] as? String) {
            "available" -> CastState.AVAILABLE
            "connecting" -> CastState.CONNECTING
            "connected" -> CastState.CONNECTED
            else -> CastState.UNAVAILABLE
        }
        deviceName = map["device"] as? String
        positionMs = ((map["positionMs"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
        durationMs = ((map["durationMs"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
        isPlaying = (map["playing"] as? Boolean) ?: false
        playerState = (map["playerState"] as? Number)?.toInt() ?: 0
        idleReason = (map["idleReason"] as? Number)?.toInt() ?: 0
        loadError = if (map.containsKey("error")) map["error"] as? String else null

        if (state != prevState ||
            playerState != prevPlayer ||
            idleReason != prevIdle ||
            loadError != prevError
        ) {
            val devPart = deviceName?.let { " · $it" }.orEmpty()
            val errPart = loadError?.let { " · error=$it" }.orEmpty()
            AppLogger.instance.log(
                "[cast] ${state.wireName} player=${castPlayerStateName(playerState)} " +
                    "idle=${castIdleReasonName(idleReason)}$devPart$errPart",
            )
        }
        notifyListeners()
    }

    suspend fun loadCurrent(
        url: String,
        container: SourceContainer,
        headers: Map<String, String>? = null,
        mime: String? = null,
        title: String? = null,
        poster: String? = null,
        subtitles: List<Subtitle> = emptyList(),
        startAtMs: Long,
        durationMs: Long = 0L,
        hlsSegmentFormat: String? = null,
        hlsVideoSegmentFormat: String? = null,
    ) {
        if (loadError != null) {
            loadError = null
            notifyListeners()
        }
        try {
            val payload = linkedMapOf<String, Any?>(
                "url" to url,
                "mime" to (mime ?: castMimeFor(container, url)),
                "subtitles" to castSubtitleMaps(subtitles),
                "startMs" to startAtMs,
            ).apply {
                if (headers != null) put("headers", headers)
                if (title != null) put("title", title)
                if (poster != null) put("poster", poster)
                if (durationMs > 0L) put("durationMs", durationMs)
                if (hlsSegmentFormat != null) put("hlsSegmentFormat", hlsSegmentFormat)
                if (hlsVideoSegmentFormat != null) {
                    put("hlsVideoSegmentFormat", hlsVideoSegmentFormat)
                }
            }
            bridgeProvider()?.loadMedia(payload)
        } catch (_: Throwable) {
        }
    }

    suspend fun play() {
        runCatching { bridgeProvider()?.play() }
    }

    suspend fun pause() {
        runCatching { bridgeProvider()?.pause() }
    }

    suspend fun seek(positionMs: Long) {
        runCatching { bridgeProvider()?.seek(positionMs) }
    }

    suspend fun stop() {
        runCatching { bridgeProvider()?.stop() }
    }

    suspend fun pickDevice() {
        runCatching { bridgeProvider()?.pickDevice() }
    }

    suspend fun startDiscovery() {
        if (!castSupported) return
        runCatching { bridgeProvider()?.startDiscovery() }
    }

    suspend fun stopDiscovery() {
        if (!castSupported) return
        runCatching { bridgeProvider()?.stopDiscovery() }
    }

    fun dispose() {
        eventJob?.cancel()
        eventJob = null
        listeners.clear()
    }
}
