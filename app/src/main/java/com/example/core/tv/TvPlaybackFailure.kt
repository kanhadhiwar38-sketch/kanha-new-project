/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/tv/tv_playback_failure.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import android.util.Log
import com.example.core.di.sl
import com.example.core.mangayomi.MangayomiManager
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.mode.sourceIdMatchesContentMode
import com.example.core.nuvio.isNuvioId
import com.example.core.provider.ProviderRegistry
import com.example.core.repository.SourceRepository
import com.example.core.zmode.EpisodeNotAvailable
import com.example.core.zmode.MatchStore
import com.example.core.zmode.NoSourceMatch
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZmodeIds
import com.example.core.zmode.sweepFailureDetail

private const val TV_FAIL_TAG = "TvPlaybackFailure"

fun nuvioPinnedForTv(showUrl: String?): String? {
    val show = if (showUrl == null) null else ZmodeIds.parseShow(showUrl)
    if (show == null || !sl.isRegistered<MatchStore>()) return null
    val source = sl.get<MatchStore>().pinnedFor(show)?.sourceId
    return if (source != null && isNuvioId(source)) source else null
}

enum class TvPlaybackLoadFailureKind {
    /** No streaming/manga/novel extensions installed for this mode. */
    NO_SOURCES_INSTALLED,

    /** Sources exist but none matched this metadata title. */
    NO_SOURCE_MATCH,

    /** A source matched the show but not this episode / returned no streams. */
    EPISODE_NOT_AVAILABLE,

    /** Network, Cloudflare, or other unexpected failure. */
    GENERIC,
}

data class TvPlaybackLoadFailure(
    val kind: TvPlaybackLoadFailureKind,
    val mode: ContentMode? = null,
    /**
     * What actually stopped the sweep, when some source never answered — a
     * timeout, a Cloudflare check, a cooldown. Null when every source did answer.
     */
    val detail: String? = null,
) {
    override fun toString(): String =
        "TvPlaybackLoadFailure($kind, mode=$mode, detail=$detail)"
}

fun playbackContentMode(showUrl: String? = null): ContentMode {
    val c = if (showUrl != null) ZmodeIds.parseShow(showUrl) else null
    if (c != null) {
        val mode = when (c.kind) {
            ZKind.MANGA -> ContentMode.MANGA
            ZKind.NOVEL -> ContentMode.NOVEL
            else -> ContentMode.ANIME
        }
        Log.d(
            TV_FAIL_TAG,
            "[tv-playback] playbackContentMode · showUrl=$showUrl -> ZKind=${c.kind} -> mode=$mode",
        )
        return mode
    }
    if (sl.isRegistered<ContentModeCubit>()) {
        val mode = sl.get<ContentModeCubit>().state
        Log.d(TV_FAIL_TAG, "[tv-playback] playbackContentMode · no showUrl -> cubit mode=$mode")
        return mode
    }
    Log.d(TV_FAIL_TAG, "[tv-playback] playbackContentMode · fallback -> ANIME")
    return ContentMode.ANIME
}

/**
 * Checks whether at least one source is *installed and enabled* for [mode].
 * Checks runtime sources, `ProviderRegistry` (TV skips eager JS loadAll),
 * and `MangayomiManager.installed`.
 */
fun hasInstalledPlaybackSources(mode: ContentMode): Boolean {
    val runtimeIds = sl.get<SourceRepository>().pickableSources.map { it.id }

    val registryIds = ArrayList<String>()
    if (sl.isRegistered<ProviderRegistry>()) {
        for (entry in sl.get<ProviderRegistry>().getAll()) {
            if (entry.enabled) {
                registryIds.add(entry.name)
            }
        }
    }

    val mangayomiIds = if (sl.isRegistered<MangayomiManager>()) {
        sl.get<MangayomiManager>().installed.map { it.source.key }
    } else {
        emptyList()
    }

    val allIds = LinkedHashSet<String>(runtimeIds.size + registryIds.size + mangayomiIds.size).apply {
        addAll(runtimeIds)
        addAll(registryIds)
        addAll(mangayomiIds)
    }

    val preview = allIds.take(5).joinToString(",") + if (allIds.size > 5) "…" else ""
    Log.d(
        TV_FAIL_TAG,
        "[tv-playback] hasInstalledPlaybackSources · mode=$mode · runtime=${runtimeIds.size} registry=${registryIds.size} ($preview)",
    )

    val result = allIds.any { id -> sourceIdMatchesContentMode(id, mode) }
    Log.d(
        TV_FAIL_TAG,
        "[tv-playback] hasInstalledPlaybackSources · mode=$mode -> $result (${allIds.size} total candidate IDs)",
    )
    return result
}

fun classifyPlaybackError(
    error: Any?,
    mode: ContentMode,
): TvPlaybackLoadFailure {
    if (error is EpisodeNotAvailable) {
        val kind = if (error.hadTitleMatch) {
            TvPlaybackLoadFailureKind.EPISODE_NOT_AVAILABLE
        } else {
            TvPlaybackLoadFailureKind.NO_SOURCE_MATCH
        }
        val detail = sweepFailureDetail(error.outcomes)
        Log.d(
            TV_FAIL_TAG,
            "[tv-playback] classifyPlaybackError · EpisodeNotAvailable -> $kind (hadTitleMatch=${error.hadTitleMatch}) detail=$detail",
        )
        return TvPlaybackLoadFailure(kind, mode = mode, detail = detail)
    }
    if (error is NoSourceMatch) {
        val hasSources = hasInstalledPlaybackSources(mode)
        val kind = if (hasSources) {
            TvPlaybackLoadFailureKind.NO_SOURCE_MATCH
        } else {
            TvPlaybackLoadFailureKind.NO_SOURCES_INSTALLED
        }
        val detail = sweepFailureDetail(error.outcomes)
        Log.d(
            TV_FAIL_TAG,
            "[tv-playback] classifyPlaybackError · NoSourceMatch -> $kind (hasSources=$hasSources) detail=$detail",
        )
        return TvPlaybackLoadFailure(kind, mode = mode, detail = detail)
    }
    Log.d(TV_FAIL_TAG, "[tv-playback] classifyPlaybackError · generic · $error")
    return TvPlaybackLoadFailure(TvPlaybackLoadFailureKind.GENERIC, mode = mode)
}

fun noSourcesFailureForPlay(showUrl: String? = null): TvPlaybackLoadFailure? {
    val mode = playbackContentMode(showUrl = showUrl)
    val hasSources = hasInstalledPlaybackSources(mode)
    Log.d(
        TV_FAIL_TAG,
        "[tv-playback] noSourcesFailureForPlay · showUrl=$showUrl -> mode=$mode hasSources=$hasSources",
    )
    if (hasSources) return null
    Log.d(
        TV_FAIL_TAG,
        "[tv-playback] noSourcesFailureForPlay -> BLOCKING PLAY (no sources installed for mode=$mode)",
    )
    return TvPlaybackLoadFailure(
        TvPlaybackLoadFailureKind.NO_SOURCES_INSTALLED,
        mode = mode,
    )
}
