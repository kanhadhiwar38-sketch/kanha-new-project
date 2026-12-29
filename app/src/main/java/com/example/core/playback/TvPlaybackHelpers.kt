/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/tv_playback_helpers.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.privacy.IncognitoMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** User-selectable TV playback rates (UI order). */
val K_TV_SPEEDS: List<Double> = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)

/**
 * Bridge contract for `SkipInterval` until `lib/core/playback/skip_service.dart` lands.
 */
interface SkipIntervalRef {
    val startMs: Long
    val endMs: Long
}

/** Parsed Z-mode show identity bridge until `lib/core/zmode/zmode_ids.dart` lands. */
data class ParsedZShowRef(
    val id: String,
    /** `"anime"`, `"movie"`, `"tv"`, `"manga"`, or `"novel"`. */
    val kind: String,
)

/**
 * Hooks connecting TV playback helpers to sibling stores not yet migrated
 * (`playback_prefs.dart`, `my_list.dart`, `zmode_ids.dart`).
 */
object TvPlaybackHelperHooks {
    @Volatile
    var autoAddToMyListEnabled: () -> Boolean = { false }

    @Volatile
    var myListContains: ((MediaItem) -> Boolean)? = null

    @Volatile
    var myListAdd: (suspend (MediaItem) -> Unit)? = null

    @Volatile
    var listStatusStoreProvider: () -> ListStatusStore? = { null }

    @Volatile
    var parseZShow: (String) -> ParsedZShowRef? = { null }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal fun launchAutoAdd(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (_: Throwable) {
                // Best-effort fire-and-forget auto-add.
            }
        }
    }
}

/**
 * LoudnessEnhancer target gain in millibels for a volume-boost percentage.
 * 100% -> 0 dB, 200% -> +6 dB (~double amplitude, matching mpv volume=2.0).
 */
fun volumeBoostToMillibels(percent: Int): Int =
    (((percent.coerceIn(100, 200) - 100) / 100.0) * 600.0).roundToInt()

/**
 * Whether to push episode progress now: at/after 92% watched, once.
 * Mirrors `PlayerCubit._maybeScrobble`; used by [TvPlaybackTracker].
 */
fun shouldScrobble(
    positionMs: Long,
    durationMs: Long,
    alreadyScrobbled: Boolean,
): Boolean = !alreadyScrobbled && durationMs > 0L && positionMs >= durationMs * 0.92

/** The OP/ED interval whose `[startMs, endMs)` contains [positionMs], else `null`. */
fun <T : SkipIntervalRef> activeSkipInterval(intervals: List<T>, positionMs: Long): T? =
    intervals.firstOrNull { positionMs in it.startMs until it.endMs }

/**
 * Same guards as the phone detail play path: auto-add on, not incognito,
 * not already listed.
 */
fun shouldAutoAddToMyList(
    autoAddEnabled: Boolean,
    incognito: Boolean,
    alreadyListed: Boolean,
): Boolean = autoAddEnabled && !incognito && !alreadyListed

/**
 * Fire-and-forget auto-add used by TV playback launch. Status is written first
 * so the cloud upsert carries `Watching` instead of `null`.
 */
fun maybeAutoAddToMyList(item: MediaItem) {
    val contains = TvPlaybackHelperHooks.myListContains ?: return
    val add = TvPlaybackHelperHooks.myListAdd ?: return
    val statusStore = TvPlaybackHelperHooks.listStatusStoreProvider() ?: return
    if (!shouldAutoAddToMyList(
            autoAddEnabled = TvPlaybackHelperHooks.autoAddToMyListEnabled(),
            incognito = IncognitoMode.on,
            alreadyListed = contains(item),
        )
    ) {
        return
    }
    TvPlaybackHelperHooks.launchAutoAdd {
        statusStore.setStatus(item, WatchStatus.WATCHING)
        add(item)
    }
}

/**
 * Identity for a TV play session when the caller did not hand us a [MediaItem].
 * Z-mode urls use the catalogue id (`mal:123`) so the row matches Detail.
 */
fun mediaItemForPlayback(
    sourceId: String,
    showUrl: String? = null,
    showTitle: String? = null,
    cover: String? = null,
    coverHeaders: Map<String, String>? = null,
    malId: Int? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
    imdbId: String? = null,
    type: ProviderType? = null,
): MediaItem? {
    val url = showUrl.orEmpty()
    val title = showTitle?.trim().orEmpty()
    if (url.isEmpty() && title.isEmpty()) return null
    val z = if (url.isEmpty()) null else TvPlaybackHelperHooks.parseZShow(url)
    return MediaItem(
        id = z?.id ?: url.ifEmpty { sourceId },
        title = title.ifEmpty { url },
        url = url.ifEmpty { sourceId },
        sourceId = sourceId,
        type = type ?: typeForZ(z?.kind) ?: ProviderType.ANIME,
        cover = cover,
        coverHeaders = coverHeaders,
        malId = malId,
        tmdbId = tmdbId,
        tmdbIsTv = tmdbIsTv,
        imdbId = imdbId,
    )
}

private fun typeForZ(kind: String?): ProviderType? = when (kind) {
    "anime" -> ProviderType.ANIME
    "movie", "tv" -> ProviderType.MOVIE
    "manga" -> ProviderType.MANGA
    "novel" -> ProviderType.NOVEL
    else -> null
}
