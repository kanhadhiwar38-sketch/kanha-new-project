/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/torrent/torrent_download_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.torrent

import com.example.core.download.TorrentDownloadClient
import com.example.core.download.TorrentDownloadProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Native Kotlin contract backing `com.spyou.watch_app/torrent_download` offline
 * torrent download engine (separate from [TorrentNativeBridge] streaming).
 */
interface TorrentDownloadNativeBridge {
    val events: Flow<TorrentDownloadProgress>
    suspend fun enqueue(
        id: String,
        uri: String,
        saveTreeUri: String?,
        allowMobileData: Boolean,
    )

    suspend fun pause(id: String)
    suspend fun resume(id: String)
    suspend fun cancel(id: String)
}

/** Global native registry wired when the Android torrent download engine initializes. */
object TorrentDownloadChannelBridge {
    @Volatile
    var bridge: TorrentDownloadNativeBridge? = null

    val fallbackEvents = MutableSharedFlow<TorrentDownloadProgress>(extraBufferCapacity = 64)
}

fun torrentDownloadProgressFromMap(map: Map<*, *>): TorrentDownloadProgress =
    TorrentDownloadProgress(
        id = map["id"] as? String ?: "",
        status = map["status"] as? String ?: "queued",
        progress = (map["progress"] as? Number)?.toDouble() ?: 0.0,
        peers = (map["peers"] as? Number)?.toInt() ?: 0,
        downloadRateBytesPerSec = (map["downSpeedBps"] as? Number)?.toLong() ?: 0L,
        filePath = map["filePath"] as? String,
        error = map["error"] as? String,
    )

/**
 * Client for the native torrent DOWNLOAD engine (offline save), implementing
 * [TorrentDownloadClient] directly for [com.example.core.download.DownloadManager].
 */
class TorrentDownloadService(
    private val bridgeProvider: () -> TorrentDownloadNativeBridge? = { TorrentDownloadChannelBridge.bridge },
) : TorrentDownloadClient {

    override suspend fun enqueue(
        id: String,
        sourceUrl: String,
        saveTreeUri: String?,
        allowMobileData: Boolean,
    ) {
        val bridge = bridgeProvider()
            ?: throw IllegalStateException("Native torrent download engine is not initialized")
        bridge.enqueue(
            id = id,
            uri = sourceUrl,
            saveTreeUri = saveTreeUri,
            allowMobileData = allowMobileData,
        )
    }

    override suspend fun pause(id: String) {
        bridgeProvider()?.pause(id)
    }

    override suspend fun resume(id: String) {
        bridgeProvider()?.resume(id)
    }

    override suspend fun cancel(id: String) {
        bridgeProvider()?.cancel(id)
    }

    override fun events(): Flow<TorrentDownloadProgress> =
        bridgeProvider()?.events ?: TorrentDownloadChannelBridge.fallbackEvents.asSharedFlow()
}
