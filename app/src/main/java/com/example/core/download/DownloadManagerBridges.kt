/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_manager.dart (bridges & contracts)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.models.VideoSource
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Storage volume available for direct downloads (Android USB/SSD/SD/internal external dir). */
data class DownloadVolumeInfo(
    val path: String,
    val label: String,
    val removable: Boolean,
)

/** Live torrent-download progress snapshot kept in memory for the UI. */
data class TorrentDownloadProgress(
    val id: String,
    val status: String,
    val progress: Double = 0.0,
    val peers: Int = 0,
    val seeds: Int = 0,
    val downloadRateBytesPerSec: Long = 0L,
    val filePath: String? = null,
    val error: String? = null,
)

/** Pluggable bridge to the torrent download engine (`lib/core/torrent/`). */
interface TorrentDownloadClient {
    fun events(): Flow<TorrentDownloadProgress> = emptyFlow()
    suspend fun enqueue(
        id: String,
        sourceUrl: String,
        saveTreeUri: String?,
        allowMobileData: Boolean,
    )

    suspend fun pause(id: String)
    suspend fun resume(id: String)
    suspend fun cancel(id: String)
}

/** Exception code used when a torrent transfer is blocked by Wi-Fi-only settings. */
class WifiOnlyTorrentException(
    message: String = "Torrents are set to Wi-Fi only",
) : Exception(message)

/** Result of sweeping alternative metadata sources for a downloadable stream. */
data class SweptDownloadSource(
    val sourceId: String,
    val streams: List<VideoSource>,
)

/**
 * Pluggable platform & cross-module hooks for [DownloadManager], keeping the
 * download orchestrator decoupled from Android Context / SAF / MediaStore,
 * `TorrentDownloadService`, and `MetadataRepository` (`zmode/`).
 */
object DownloadManagerHooks {
    /** Provides the app's temporary cache directory (`context.cacheDir`). */
    @Volatile
    var tempDirProvider: (() -> File)? = null

    /** Best-effort request for notification runtime permission on Android 13+. */
    @Volatile
    var requestNotificationPermission: (suspend () -> Unit)? = null

    /** Checks if a `content://` DocumentFile exists (via Android `DocumentFile`). */
    @Volatile
    var documentExists: (suspend (uri: String) -> Boolean)? = null

    /** Queries byte size of a `content://` DocumentFile (-1 if unknown). */
    @Volatile
    var documentSize: (suspend (uri: String) -> Long)? = null

    /** Creates an output stream or SAF document URI for streaming direct downloads into a tree. */
    @Volatile
    var createSafTreeDocument: (
        suspend (treeUri: String, filename: String, mimeType: String) -> SafDocumentHandle?
    )? = null

    /** Moves a local file into a granted SAF tree URI and returns its new `content://` URI. */
    @Volatile
    var moveIntoSafTree: (
        suspend (localPath: String, treeUri: String, filename: String, mimeType: String) -> String?
    )? = null

    /** Moves a local file into public Downloads under [directory] via MediaStore. */
    @Volatile
    var moveFileToSharedDownloads: (
        suspend (localPath: String, directory: String, mimeType: String?) -> String?
    )? = null

    /** Finds an existing MediaStore Downloads URI matching [filename] + [directory] so it can be replaced cleanly. */
    @Volatile
    var findInSharedDownloads: (suspend (filename: String, directory: String) -> String?)? = null

    /** Deletes a file or `content://` document (MediaStore/DocumentFile aware). */
    @Volatile
    var deleteUriOrMediaFile: (suspend (uriOrPath: String) -> Unit)? = null

    /** Lists writable app-external storage volumes for TV/device volume picker. */
    @Volatile
    var listDownloadVolumes: (suspend () -> List<DownloadVolumeInfo>)? = null

    /** Remuxes concatenated MPEG-TS [inputPath] (+ optional [audioPath]) into MP4 [outputPath]. */
    @Volatile
    var remuxTsToMp4: (suspend (inputPath: String, outputPath: String, audioPath: String?) -> Boolean)? =
        null

    /** Reads whether mobile data torrents are enabled (`TorrentPrefs.allowMobileData`). */
    @Volatile
    var allowTorrentMobileData: (() -> Boolean)? = null

    /** Returns true when [episodeUrl] belongs to Z Mode (`zm://...`). */
    @Volatile
    var isZmodeUrl: ((episodeUrl: String) -> Boolean)? = null

    /** Sweeps Z Mode metadata candidates for a stream list matching [predicate]. */
    @Volatile
    var sweepAlternateSource: (
        suspend (episodeUrl: String, predicate: (List<VideoSource>) -> Boolean) -> SweptDownloadSource?
    )? = null
}

/** Handle returned when streaming a direct download directly into a SAF document. */
interface SafDocumentHandle {
    val uri: String
    fun openOutputStream(): java.io.OutputStream
    fun delete()
}
