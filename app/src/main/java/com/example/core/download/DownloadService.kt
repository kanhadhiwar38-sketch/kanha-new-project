/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Suffix appended to an HLS `.ts` path when demuxed/separate audio is fetched
 * alongside the video stream. Shared across [DownloadService], `HlsDownloader`,
 * and `DownloadManager`.
 */
const val HLS_AUDIO_SUFFIX = ".audio"

data class DownloadLiveUpdatesState(
    val supported: Boolean = false,
    val enabled: Boolean = false,
)

/** Request parameters passed to the pluggable HLS download runner. */
data class HlsDownloadRequest(
    val client: OkHttpClient,
    val url: String,
    val headers: Map<String, String>,
    val outputPath: String,
    val preferredQuality: String,
    val connections: Int?,
    val checkpointDirectory: File,
    val onSegmentBytes: (bytes: Long, cached: Boolean) -> Unit,
    val onProgress: (progress: Double) -> Unit,
    val canceled: () -> Boolean,
)

/**
 * Pluggable platform & downloader hooks for [DownloadService], separating the
 * orchestration service from native Android ForegroundService / MediaStore /
 * SAF / TsRemuxer implementations and `HlsDownloader` (pending migration).
 */
object DownloadServiceHooks {
    /** App documents/support root directory provider (`context.filesDir`). */
    @Volatile
    var documentsDirProvider: (() -> File)? = null

    /** Executes an HLS download and returns `null` on success or a failure message. */
    @Volatile
    var runHlsDownload: (suspend (HlsDownloadRequest) -> String?)? = null

    /** Stream-copy remuxes MPEG-TS [inputPath] (plus optional [audioPath]) into MP4 [outputPath]. */
    @Volatile
    var remuxTsToMp4: (suspend (inputPath: String, outputPath: String, audioPath: String?) -> Boolean)? = null

    /** Copies/moves [inputPath] to a granted SAF tree URI and returns the resulting URI, or null. */
    @Volatile
    var exportToSafTree: (suspend (inputPath: String, treeUri: String) -> String?)? = null

    /** Exports [inputPath] to shared Downloads under [directory] and returns path/URI, or null. */
    @Volatile
    var exportToPublicDownloads: (suspend (inputPath: String, directory: String) -> String?)? = null

    /** Current network reachability check for the background download worker. */
    @Volatile
    var isOnline: (suspend () -> Boolean)? = null

    /** Foreground-service / notification controller hooks when backed by an Android Service. */
    @Volatile
    var isForegroundRunning: (() -> Boolean)? = null

    @Volatile
    var startForegroundService: (suspend () -> Boolean)? = null

    @Volatile
    var stopForegroundService: (suspend () -> Unit)? = null

    @Volatile
    var forwardCommandToService: (suspend (method: String, data: Map<String, Any?>?) -> Unit)? = null

    @Volatile
    var liveUpdatesQuery: (suspend () -> DownloadLiveUpdatesState)? = null

    @Volatile
    var setLiveUpdatesHandler: (suspend (Boolean) -> Unit)? = null

    @Volatile
    var openPromotionSettingsHandler: (suspend () -> Unit)? = null

    @Volatile
    var consumeOpenDownloadsHandler: (suspend () -> Boolean)? = null

    @Volatile
    var observeNotificationHandler: ((Map<String, Any?>) -> Unit)? = null
}

private data class DownloadServiceEvent(
    val method: String,
    val data: Map<String, Any?>?,
)

/**
 * Foreground-service host & event bus for HLS downloads so transfers continue
 * with the app backgrounded, screen off, or swiped away on Android.
 *
 * Completions are persisted as small JSON marker files under
 * [resultsDir] so UI state reconciles work that finished while killed.
 */
class DownloadService private constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val events = MutableSharedFlow<DownloadServiceEvent>(
        replay = 0,
        extraBufferCapacity = 256,
    )

    @Volatile
    private var worker: DownloadWorker? = null

    @Volatile
    private var initialized = false

    fun on(method: String): Flow<Map<String, Any?>?> = events
        .filter { it.method == method }
        .map { it.data }

    internal fun emitEvent(method: String, data: Map<String, Any?>? = null) {
        events.tryEmit(DownloadServiceEvent(method, data))
    }

    suspend fun isRunning(): Boolean {
        DownloadServiceHooks.isForegroundRunning?.let { return it() }
        return worker?.hasActiveWork() == true
    }

    suspend fun startService(): Boolean {
        ensureWorkerStarted()
        val nativeStart = DownloadServiceHooks.startForegroundService
        return nativeStart?.invoke() ?: true
    }

    fun invoke(method: String, data: Map<String, Any?>? = null) {
        val forward = DownloadServiceHooks.forwardCommandToService
        if (forward != null) {
            scope.launch {
                runCatching { forward(method, data) }
            }
            return
        }
        ensureWorkerStarted().dispatch(method, data)
    }

    /**
     * Dispatches a command directly to the in-process [DownloadWorker].
     * Called by a native Android `Service` wrapper when handling intents/commands.
     */
    fun dispatchWorkerCommand(method: String, data: Map<String, Any?>? = null) {
        ensureWorkerStarted().dispatch(method, data)
    }

    suspend fun ensureWorkerReady() {
        ensureWorkerStarted().restorePendingJobs()
    }

    private fun ensureWorkerStarted(): DownloadWorker {
        worker?.let { return it }
        return synchronized(this) {
            worker ?: DownloadWorker(this, scope).also {
                worker = it
                it.start()
            }
        }
    }

    companion object {
        val instance: DownloadService by lazy { DownloadService() }

        const val CHANNEL_ID = "zangetsu_downloads"
        const val SHARED_DIR = "Zangetsu"
        const val RESULTS_DIR_NAME = ".results"

        fun documentsDirectory(): File {
            val dir = DownloadServiceHooks.documentsDirProvider?.invoke()
                ?: ChapterDownloadStoreHooks.appSupportDirProvider?.invoke()
                ?: throw IllegalStateException(
                    "DownloadService documents directory not initialized; set DownloadServiceHooks.documentsDirProvider",
                )
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

        suspend fun liveUpdates(): DownloadLiveUpdatesState {
            return try {
                DownloadServiceHooks.liveUpdatesQuery?.invoke() ?: DownloadLiveUpdatesState()
            } catch (_: Exception) {
                DownloadLiveUpdatesState()
            }
        }

        suspend fun setLiveUpdates(enabled: Boolean) {
            DownloadServiceHooks.setLiveUpdatesHandler?.invoke(enabled)
        }

        suspend fun openPromotionSettings() {
            DownloadServiceHooks.openPromotionSettingsHandler?.invoke()
        }

        suspend fun consumeOpenDownloads(): Boolean =
            DownloadServiceHooks.consumeOpenDownloadsHandler?.invoke() ?: false

        fun observe(data: Map<String, Any?>) {
            DownloadServiceHooks.observeNotificationHandler?.invoke(data)
        }

        suspend fun initialize() {
            if (instance.initialized) return
            HlsDownloader.bindDownloadHooks()
            instance.initialized = true
        }

        /** Directory where completion markers are dropped for kill recovery. */
        fun resultsDir(): File = File(documentsDirectory(), "$SHARED_DIR/$RESULTS_DIR_NAME")

        fun directJournal(): DownloadJournal =
            DownloadJournal(File(documentsDirectory(), "$SHARED_DIR/.direct-jobs"))

        /** Private job journal shared between UI and background worker. */
        fun jobJournal(): HlsDownloadJournal =
            HlsDownloadJournal(File(documentsDirectory(), "$SHARED_DIR/.jobs"))
    }
}
