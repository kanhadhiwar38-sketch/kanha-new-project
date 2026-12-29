/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/download_record.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

/** Lifecycle of one downloaded episode/movie. */
enum class DownloadStatus(val wireName: String) {
    QUEUED("queued"),
    RESOLVING("resolving"),
    DOWNLOADING("downloading"),
    WAITING_FOR_NETWORK("waitingForNetwork"),
    RETRYING("retrying"),
    FINALIZING("finalizing"),
    PAUSED("paused"),
    DONE("done"),
    FAILED("failed"),
    UNSUPPORTED("unsupported"),
    CANCELED("canceled"),
    ;

    companion object {
        fun fromWire(name: String?): DownloadStatus =
            entries.firstOrNull { it.wireName == name } ?: QUEUED
    }
}

/** A subtitle track saved to disk alongside a download for offline playback. */
data class OfflineSubtitle(
    val lang: String,
    val label: String? = null,
    val path: String,
    /** Public sidecar copy discoverable by players scanning the video folder. */
    val publicPath: String? = null,
    val isDefault: Boolean = false,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "lang" to lang,
        "label" to label,
        "path" to path,
        "publicPath" to publicPath,
        "default" to isDefault,
    )

    companion object {
        fun fromMap(raw: Map<*, *>): OfflineSubtitle = OfflineSubtitle(
            lang = raw["lang"] as? String ?: "Sub",
            label = raw["label"] as? String,
            path = raw["path"] as? String ?: "",
            publicPath = raw["publicPath"] as? String,
            isDefault = raw["default"] == true,
        )
    }
}

/**
 * A single video download record persisted in the `downloads` box so the
 * library survives restarts. [id] is deterministic per `(source, episode)`.
 */
data class DownloadRecord(
    val id: String,
    val sourceId: String,
    val showId: String,
    val showTitle: String,
    val cover: String? = null,
    val coverHeaders: Map<String, String>? = null,
    val showUrl: String,
    val episodeId: String,
    val episodeUrl: String,
    val episodeNumber: Double? = null,
    val episodeSeason: Int? = null,
    val episodeTitle: String,
    val episodeThumbnail: String? = null,
    val category: String,
    val quality: String,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Double = 0.0,
    val bytesTotal: Long = 0L,
    val filePath: String? = null,
    val supersededPath: String? = null,
    val error: String? = null,
    val subtitles: List<OfflineSubtitle> = emptyList(),
    val malId: Int? = null,
    val isTorrent: Boolean = false,
    val createdAt: Long,
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED ||
            status == DownloadStatus.RESOLVING ||
            status == DownloadStatus.DOWNLOADING ||
            status == DownloadStatus.WAITING_FOR_NETWORK ||
            status == DownloadStatus.RETRYING ||
            status == DownloadStatus.FINALIZING ||
            status == DownloadStatus.PAUSED

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "sourceId" to sourceId,
        "showId" to showId,
        "showTitle" to showTitle,
        "cover" to cover,
        "coverHeaders" to coverHeaders,
        "showUrl" to showUrl,
        "episodeId" to episodeId,
        "episodeUrl" to episodeUrl,
        "episodeNumber" to episodeNumber,
        "episodeSeason" to episodeSeason,
        "episodeTitle" to episodeTitle,
        "episodeThumbnail" to episodeThumbnail,
        "category" to category,
        "quality" to quality,
        "status" to status.wireName,
        "progress" to progress,
        "bytesTotal" to bytesTotal,
        "filePath" to filePath,
        "supersededPath" to supersededPath,
        "error" to error,
        "subtitles" to subtitles.map { it.toMap() },
        "malId" to malId,
        "isTorrent" to isTorrent,
        "createdAt" to createdAt,
    )

    companion object {
        fun fromMap(raw: Map<*, *>): DownloadRecord {
            val headersRaw = raw["coverHeaders"] as? Map<*, *>
            val headers = headersRaw?.entries?.associate { (k, v) ->
                k.toString() to v.toString()
            }
            val subsRaw = raw["subtitles"] as? List<*> ?: emptyList<Any?>()
            val subs = subsRaw
                .filterIsInstance<Map<*, *>>()
                .map { OfflineSubtitle.fromMap(it) }
                .filter { it.path.isNotEmpty() }
            return DownloadRecord(
                id = raw["id"] as String,
                sourceId = raw["sourceId"] as? String ?: "",
                showId = raw["showId"] as? String ?: "",
                showTitle = raw["showTitle"] as? String ?: "",
                cover = raw["cover"] as? String,
                coverHeaders = headers,
                showUrl = raw["showUrl"] as? String ?: "",
                episodeId = raw["episodeId"] as? String ?: "",
                episodeUrl = raw["episodeUrl"] as? String ?: "",
                episodeNumber = (raw["episodeNumber"] as? Number)?.toDouble(),
                episodeSeason = (raw["episodeSeason"] as? Number)?.toInt(),
                episodeTitle = raw["episodeTitle"] as? String ?: "",
                episodeThumbnail = raw["episodeThumbnail"] as? String,
                category = raw["category"] as? String ?: "sub",
                quality = raw["quality"] as? String ?: "best",
                status = DownloadStatus.fromWire(raw["status"] as? String),
                progress = (raw["progress"] as? Number)?.toDouble() ?: 0.0,
                bytesTotal = (raw["bytesTotal"] as? Number)?.toLong() ?: 0L,
                filePath = raw["filePath"] as? String,
                supersededPath = raw["supersededPath"] as? String,
                error = raw["error"] as? String,
                subtitles = subs,
                malId = (raw["malId"] as? Number)?.toInt(),
                isTorrent = raw["isTorrent"] as? Boolean ?: false,
                createdAt = (raw["createdAt"] as? Number)?.toLong() ?: 0L,
            )
        }
    }
}
