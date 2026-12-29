/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/download/chapter_download.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.download

import com.example.core.mode.ContentMode
import java.util.Locale

enum class ChapterDownloadStatus {
    QUEUED,
    DOWNLOADING,
    DONE,
    FAILED,
    ;

    val wireName: String
        get() = name.lowercase(Locale.ROOT)
}

/**
 * One saved manga or novel chapter. Kept separate from [DownloadRecord] so
 * reading downloads stay lightweight and independent of HLS/video fields.
 */
data class ChapterDownload(
    /** `sourceId|chapterUrl` — stable across chapter-list refetches. */
    val id: String,
    val sourceId: String,
    val showId: String,
    val showTitle: String,
    val cover: String? = null,
    val thumbnail: String? = null,
    val chapterId: String,
    val chapterUrl: String,
    val chapterTitle: String,
    val mode: ContentMode,
    val status: ChapterDownloadStatus,
    val pageCount: Int = 0,
    val pagesDone: Int = 0,
    val bytes: Long = 0L,
    val error: String? = null,
    val createdAt: Long = 0L,
    val pagePaths: List<String> = emptyList(),
    val textPath: String? = null,
    val number: Double? = null,
    val archivePath: String? = null,
) {
    val isActive: Boolean
        get() = status == ChapterDownloadStatus.QUEUED ||
            status == ChapterDownloadStatus.DOWNLOADING

    val progress: Double
        get() = when {
            status == ChapterDownloadStatus.DONE -> 1.0
            pageCount <= 0 -> 0.0
            else -> (pagesDone.toDouble() / pageCount.toDouble()).coerceIn(0.0, 1.0)
        }

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "sourceId" to sourceId,
        "showId" to showId,
        "showTitle" to showTitle,
        "cover" to cover,
        "thumbnail" to thumbnail,
        "chapterId" to chapterId,
        "chapterUrl" to chapterUrl,
        "chapterTitle" to chapterTitle,
        "mode" to mode.name.lowercase(Locale.ROOT),
        "status" to status.wireName,
        "pageCount" to pageCount,
        "pagesDone" to pagesDone,
        "bytes" to bytes,
        "error" to error,
        "createdAt" to createdAt,
        "pagePaths" to pagePaths,
        "textPath" to textPath,
        "number" to number,
        "archivePath" to archivePath,
    )

    companion object {
        fun idFor(sourceId: String, chapterUrl: String): String = "$sourceId|$chapterUrl"

        fun fromJson(raw: Any?): ChapterDownload? {
            if (raw !is Map<*, *>) return null
            val id = raw["id"]
            if (id !is String || id.isEmpty()) return null
            val modeName = raw["mode"] as? String
            val mode = ContentMode.entries.firstOrNull {
                it.name.equals(modeName, ignoreCase = true)
            } ?: ContentMode.MANGA
            // Anything caught mid-flight when the app died is failed, not downloading.
            val status = when (raw["status"]) {
                "done" -> ChapterDownloadStatus.DONE
                "failed" -> ChapterDownloadStatus.FAILED
                else -> ChapterDownloadStatus.FAILED
            }
            val pathsRaw = raw["pagePaths"]
            val pagePaths = if (pathsRaw is List<*>) {
                pathsRaw.map { it.toString() }
            } else {
                emptyList()
            }
            return ChapterDownload(
                id = id,
                sourceId = raw["sourceId"]?.toString().orEmpty(),
                showId = raw["showId"]?.toString().orEmpty(),
                showTitle = raw["showTitle"]?.toString().orEmpty(),
                cover = raw["cover"] as? String,
                thumbnail = raw["thumbnail"] as? String,
                chapterId = raw["chapterId"]?.toString().orEmpty(),
                chapterUrl = raw["chapterUrl"]?.toString().orEmpty(),
                chapterTitle = raw["chapterTitle"]?.toString().orEmpty(),
                mode = mode,
                status = status,
                pageCount = (raw["pageCount"] as? Number)?.toInt() ?: 0,
                pagesDone = (raw["pagesDone"] as? Number)?.toInt() ?: 0,
                bytes = (raw["bytes"] as? Number)?.toLong() ?: 0L,
                error = raw["error"] as? String,
                createdAt = (raw["createdAt"] as? Number)?.toLong() ?: 0L,
                pagePaths = pagePaths,
                textPath = raw["textPath"] as? String,
                number = (raw["number"] as? Number)?.toDouble(),
                archivePath = raw["archivePath"] as? String,
            )
        }
    }
}
