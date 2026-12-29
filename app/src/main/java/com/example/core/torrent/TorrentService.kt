/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/torrent/torrent_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.torrent

import com.example.core.download.WifiOnlyTorrentException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicInteger

enum class TorrentState {
    FINDING,
    BUFFERING,
    READY,
    ERROR,
    ;

    companion object {
        fun fromWire(value: String?): TorrentState = when (value) {
            "finding" -> FINDING
            "buffering" -> BUFFERING
            "ready" -> READY
            "error" -> ERROR
            else -> FINDING
        }
    }
}

data class TorrentProgress(
    val id: String,
    val state: TorrentState,
    val bufferPct: Double,
    val peers: Int,
    val downSpeedBps: Int,
    val error: String? = null,
) {
    companion object {
        fun fromMap(map: Map<*, *>): TorrentProgress = TorrentProgress(
            id = map["id"] as? String ?: "",
            state = TorrentState.fromWire(map["state"] as? String),
            bufferPct = (map["bufferPct"] as? Number)?.toDouble() ?: 0.0,
            peers = (map["peers"] as? Number)?.toInt() ?: 0,
            downSpeedBps = (map["downSpeedBps"] as? Number)?.toInt() ?: 0,
            error = map["error"] as? String,
        )
    }
}

data class TorrentStreamHandle(
    val id: String,
    val localUrl: String,
)

/** Native Kotlin contract backing `com.spyou.watch_app/torrent` streaming engine. */
interface TorrentNativeBridge {
    val events: Flow<TorrentProgress>
    suspend fun startStream(uri: String, allowMobileData: Boolean, fileIndex: Int?): Map<String, Any?>
    suspend fun stopStream(id: String)
}

/** Global native registry wired when Android native torrent engine initializes. */
object TorrentChannelBridge {
    @Volatile
    var streamBridge: TorrentNativeBridge? = null

    val fallbackEvents = MutableSharedFlow<TorrentProgress>(extraBufferCapacity = 64)
}

/**
 * Coordinates the native libtorrent streaming session, enforcing single-active
 * cleanup before starting a replacement stream.
 */
class TorrentService(
    private val bridgeProvider: () -> TorrentNativeBridge? = { TorrentChannelBridge.streamBridge },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val generation = AtomicInteger(0)

    private var activeId: String? = null
    private var opening: Deferred<Map<String, Any?>>? = null
    private var stopping: Deferred<Unit>? = null

    /**
     * Starts streaming a magnet/`.torrent`; returns the torrent id + local HTTP URL.
     * Throws [WifiOnlyTorrentException] when metered + [allowMobileData] is false,
     * [CancellationException] if superseded, or engine error.
     */
    suspend fun startStream(
        uri: String,
        allowMobileData: Boolean = false,
        fileIndex: Int? = null,
    ): TorrentStreamHandle {
        val gen = generation.incrementAndGet()
        stopCurrent()
        if (generation.get() != gen) {
            throw IllegalStateException("torrent request cancelled")
        }
        val bridge = bridgeProvider()
            ?: throw IllegalStateException("Native torrent streaming engine is not initialized")

        val job = scope.async {
            bridge.startStream(uri = uri, allowMobileData = allowMobileData, fileIndex = fileIndex)
        }
        synchronized(lock) { opening = job }
        val res = try {
            job.await()
        } finally {
            synchronized(lock) {
                if (opening === job) opening = null
            }
        }
        if (generation.get() != gen) {
            throw IllegalStateException("torrent request cancelled")
        }
        val id = res["id"] as? String ?: ""
        synchronized(lock) { activeId = id }
        return TorrentStreamHandle(
            id = id,
            localUrl = res["localUrl"] as? String ?: "",
        )
    }

    fun events(): Flow<TorrentProgress> =
        bridgeProvider()?.events ?: TorrentChannelBridge.fallbackEvents.asSharedFlow()

    suspend fun stop(id: String) {
        generation.incrementAndGet()
        stopCurrent(id = id)
    }

    private suspend fun stopCurrent(id: String? = null) {
        val previous: Deferred<Unit>?
        val curOpening: Deferred<Map<String, Any?>>?
        val curActive: String?
        synchronized(lock) {
            previous = stopping
            curOpening = opening
            curActive = activeId
            if (previous != null && curOpening == null && curActive == null) {
                return@synchronized
            }
            if (curOpening == null && curActive == null && id == null) {
                return
            }
            opening = null
            activeId = null
        }

        if (previous != null && curOpening == null && curActive == null) {
            previous.await()
            return
        }

        val targetId = id ?: curActive ?: ""
        val op = scope.async<Unit> {
            previous?.await()
            try {
                bridgeProvider()?.stopStream(targetId)
                Unit
            } finally {
                // An old native worker must finish cleanup before a new torrent starts.
                if (curOpening != null) {
                    try {
                        curOpening.await()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        synchronized(lock) { stopping = op }
        try {
            op.await()
        } finally {
            synchronized(lock) {
                if (stopping === op) stopping = null
            }
        }
    }
}
