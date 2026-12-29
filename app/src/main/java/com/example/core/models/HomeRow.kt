/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/home_row.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Temporary bridge contracts for not-yet-migrated types referenced by
 * `lib/core/models/home_row.dart`. Will be replaced directly as each file lands:
 * - [HomeRowTrackerItem] -> `TrackerListItem` (`lib/core/tracker/tracker.dart`)
 * - [HomeRowKind] -> `ZKind` (`lib/core/zmode/zmode_ids.dart`)
 */
interface HomeRowTrackerItem

enum class HomeRowKind {
    ANIME,
    MOVIE,
    TV,
    MANGA,
    NOVEL,
}

// ── Fixed row ids ───────────────────────────────────────────────────────────

const val LOCAL_CONTINUE_ROW_ID: String = "local:continue"
const val TRACKER_CONTINUE_ROW_ID: String = "tracker:continue"
const val NEW_EPISODES_ROW_ID: String = "tracker:new-episodes"

/**
 * Video layouts only — `with_watch_providers` is a TMDB parameter, so the rail
 * has nothing to show on an anime/manga layout.
 */
const val STREAMING_SERVICES_ROW_ID: String = "local:streaming-services"

/**
 * Statuses that get a row, in default order. Completed is deliberately excluded:
 * it's the whole backlog, unbounded and rarely browsed from a home screen.
 */
val trackerListRowStatuses: List<WatchStatus> = listOf(
    WatchStatus.WATCHING,
    WatchStatus.PLANNING,
    WatchStatus.PAUSED,
    WatchStatus.DROPPED,
)

/**
 * Every tracker-driven row id, in default order — continue and new episodes
 * first, then the status buckets. Derived so the two lists cannot drift apart.
 */
val trackerRowIds: List<String> = buildList {
    add(TRACKER_CONTINUE_ROW_ID)
    add(NEW_EPISODES_ROW_ID)
    for (s in trackerListRowStatuses) {
        add("tracker:${s.key}")
    }
}

/**
 * The tracker rows [kind] can actually fill. Reading has no episode feed —
 * `hasNewEpisode` is false for manga and novel — so a reading layout never
 * gets the new-episodes row.
 */
fun trackerRowIdsFor(kind: HomeRowKind?): List<String> =
    if (kind == HomeRowKind.MANGA || kind == HomeRowKind.NOVEL) {
        trackerRowIds.filter { it != NEW_EPISODES_ROW_ID }
    } else {
        trackerRowIds
    }

/**
 * Whether [id] is one of the tracker rows (they default to hidden and only
 * exist where a tracker can answer).
 */
fun isTrackerRowId(id: String): Boolean = id.startsWith("tracker:")

/**
 * Exact Kotlin port of `lib/core/models/home_row.dart`.
 *
 * One row of the customizable home screen, in the arrangement the user saved
 * (Settings -> Interface -> Appearance -> Home rows). Sealed so phone and TV
 * render exhaustively by type while the persistence id stays a plain string.
 */
sealed class HomeRow {
    /**
     * Stable persistence id: `'local:continue'`, `'tracker:<status>'`,
     * `'section:<catalogue row title>'`.
     */
    abstract val id: String
}

/**
 * The local Continue Watching / Continue Reading row, driven by the watch /
 * read history store. Self-gates on sign-in and history.
 */
data object LocalContinueHomeRow : HomeRow() {
    override val id: String = LOCAL_CONTINUE_ROW_ID
}

/**
 * A provider-defined browse row (AniList / MAL / TMDB / Simkl / CloudStream
 * section). Wraps the section unchanged.
 */
data class ProviderHomeRow(
    val section: HomeSection,
) : HomeRow() {
    override val id: String
        get() = "section:${section.title}"
}

/**
 * In-progress entries of the connected tracker — "continue on the tracker":
 * watching/reading entries with progress, most recently updated first.
 */
data class TrackerContinueHomeRow(
    val items: List<HomeRowTrackerItem>,
    /** Which tracker answered (e.g. "AniList"). */
    val trackerName: String,
) : HomeRow() {
    override val id: String = TRACKER_CONTINUE_ROW_ID
}

/**
 * Watching entries that have released episodes the user hasn't seen.
 * Only exists for anime/video layouts; reading has no equivalent.
 */
data class NewEpisodesHomeRow(
    val items: List<HomeRowTrackerItem>,
    val trackerName: String,
) : HomeRow() {
    override val id: String = NEW_EPISODES_ROW_ID
}

/**
 * One status bucket of the connected tracker's library (watching, planning,
 * paused, dropped). Reading modes relabel them in UI without changing IDs.
 */
data class TrackerListHomeRow(
    val status: WatchStatus,
    val items: List<HomeRowTrackerItem>,
    val trackerName: String,
) : HomeRow() {
    override val id: String
        get() = "tracker:${status.key}"
}

/**
 * The streaming-service rail: a horizontal strip of service logos (Netflix,
 * Prime Video, Crunchyroll, …) for the user's country.
 * Carries no items because the rail fetches its own country-scoped list.
 */
data object StreamingServicesHomeRow : HomeRow() {
    override val id: String = STREAMING_SERVICES_ROW_ID
}
