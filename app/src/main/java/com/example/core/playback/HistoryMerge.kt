/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/history_merge.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.privacy.IncognitoMode
import kotlinx.coroutines.CancellationException
import kotlin.math.truncate

/**
 * Bridge models & store interfaces for `WatchHistory`, `ResumeStore`,
 * `MatchStore`, and `ZmodeIds` until those files land.
 */
data class HistoryEntryMergeRef(
    val sourceId: String,
    val showId: String,
    val showTitle: String,
    val cover: String?,
    val coverHeaders: Map<String, String>?,
    val thumbnail: String?,
    val showUrl: String,
    val category: String,
    val episodeId: String,
    val episodeNumber: Double?,
    val episodeUrl: String,
    val position: Long,
    val duration: Long,
    val updatedAt: Long,
    val malId: Int?,
)

data class ResumeMarkMergeRef(
    val position: Long,
    val duration: Long,
)

data class SourceMatchMergeRef(
    val sourceId: String,
    val showUrl: String,
    val showId: String,
    val showTitle: String,
    val pinned: Boolean,
)

interface WatchHistoryMergeBridge {
    val syncMetaBoxName: String
    fun all(): List<HistoryEntryMergeRef>
    suspend fun save(entry: HistoryEntryMergeRef, flush: Boolean)
    suspend fun remove(sourceId: String, showId: String)
}

interface ResumeStoreMergeBridge {
    fun get(sourceId: String, showId: String, episodeId: String): ResumeMarkMergeRef?
    suspend fun save(
        sourceId: String,
        showId: String,
        episodeId: String,
        position: Long,
        duration: Long,
    )
}

interface MatchStoreMergeBridge {
    suspend fun pin(kind: String, canonicalId: String, match: SourceMatchMergeRef)
}

interface ZmodeIdsMergeBridge {
    val sourceId: String
    fun showUrl(kind: String, canonicalId: String): String
    fun episodeUrl(kind: String, canonicalId: String, episode: Int): String
}

/**
 * Moves Continue Watching rows saved under a source onto the catalogue title
 * they belong to. Runs once. Only rows carrying a MAL id are touched so the
 * merge never guesses.
 */
object HistoryCanonicalMerge {
    /** Lives in the box `WatchHistory` already opens for its sync bookkeeping. */
    const val FLAG_KEY = "history_canonical_merge_v1"

    /** Returns how many rows were moved. Never throws. */
    suspend fun runOnce(
        history: WatchHistoryMergeBridge,
        resume: ResumeStoreMergeBridge,
        matches: MatchStoreMergeBridge,
        zmodeIds: ZmodeIdsMergeBridge,
    ): Int {
        // Incognito refuses history/resume writes; leave the flag unset for a later launch.
        if (IncognitoMode.on) return 0
        if (!isBoxOpen(history.syncMetaBoxName)) return 0
        val meta = openBoxSafelyBlocking(history.syncMetaBoxName)
        if (meta[FLAG_KEY] == true) return 0

        var moved = 0
        try {
            val rows = history.all()
            val canonicalAt = HashMap<String, Long>()
            for (r in rows) {
                if (r.sourceId == zmodeIds.sourceId) {
                    canonicalAt[r.showId] = r.updatedAt
                }
            }
            for (e in rows) {
                if (e.sourceId == zmodeIds.sourceId) continue
                val malId = e.malId
                val n = e.episodeNumber
                if (malId == null || n == null || n <= 0.0 || n != truncate(n)) continue

                val kind = "anime"
                val canonicalId = "mal:$malId"
                val showUrl = zmodeIds.showUrl(kind, canonicalId)
                val ep = n.toInt()
                val newer = canonicalAt[showUrl]
                val stale = newer != null && newer > e.updatedAt
                if (!stale) {
                    if (e.showUrl.isNotEmpty()) {
                        matches.pin(
                            kind = kind,
                            canonicalId = canonicalId,
                            match = SourceMatchMergeRef(
                                sourceId = e.sourceId,
                                showUrl = e.showUrl,
                                showId = e.showId,
                                showTitle = e.showTitle,
                                pinned = false,
                            ),
                        )
                    }
                    val mark = resume.get(e.sourceId, e.showId, e.episodeId)
                    resume.save(
                        sourceId = zmodeIds.sourceId,
                        showId = showUrl,
                        episodeId = "$ep",
                        position = mark?.position ?: e.position,
                        duration = mark?.duration ?: e.duration,
                    )
                    history.save(
                        entry = HistoryEntryMergeRef(
                            sourceId = zmodeIds.sourceId,
                            showId = showUrl,
                            showTitle = e.showTitle,
                            cover = e.cover,
                            coverHeaders = e.coverHeaders,
                            thumbnail = e.thumbnail,
                            showUrl = showUrl,
                            category = e.category,
                            episodeId = "$ep",
                            episodeNumber = n,
                            episodeUrl = zmodeIds.episodeUrl(kind, canonicalId, ep),
                            position = e.position,
                            duration = e.duration,
                            updatedAt = e.updatedAt,
                            malId = malId,
                        ),
                        flush = true,
                    )
                    canonicalAt[showUrl] = e.updatedAt
                }
                history.remove(e.sourceId, e.showId)
                moved++
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Whatever moved, moved; flag is still set so a partial throw won't loop forever.
        }
        meta.put(FLAG_KEY, true)
        return moved
    }
}
