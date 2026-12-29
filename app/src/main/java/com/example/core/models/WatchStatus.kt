/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/watch_status.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Exact Kotlin port of `WatchStatus` from `lib/core/models/watch_status.dart`.
 *
 * A title's place in the user's library — the same set AniList / MAL / Simkl
 * use. Stored locally (and pushed to AniList for anime). Used to organise My
 * List and drive the "Add to List" status sheet.
 */
enum class WatchStatus(
    /** Persisted key (matches the Dart enum `.name`). */
    val key: String,
    /** Human label for the sheet + section headers. */
    val label: String,
    /** Short label for filter chips / section headers. */
    val shortLabel: String,
    /** AniList `MediaListStatus` value. */
    val anilist: String,
    /** MyAnimeList `my_list_status.status` value. */
    val mal: String,
    /** Simkl list name (`to` field on `/sync/add-to-list`). */
    val simkl: String,
) {
    PLANNING(
        key = "planning",
        label = "Plan to Watch",
        shortLabel = "Planning",
        anilist = "PLANNING",
        mal = "plan_to_watch",
        simkl = "plantowatch",
    ),
    WATCHING(
        key = "watching",
        label = "Watching",
        shortLabel = "Watching",
        anilist = "CURRENT",
        mal = "watching",
        simkl = "watching",
    ),
    COMPLETED(
        key = "completed",
        label = "Completed",
        shortLabel = "Completed",
        anilist = "COMPLETED",
        mal = "completed",
        simkl = "completed",
    ),
    PAUSED(
        key = "paused",
        label = "Paused",
        shortLabel = "Paused",
        anilist = "PAUSED",
        mal = "on_hold",
        simkl = "hold",
    ),
    DROPPED(
        key = "dropped",
        label = "Dropped",
        shortLabel = "Dropped",
        anilist = "DROPPED",
        mal = "dropped",
        simkl = "dropped",
    ),
}

/**
 * [WatchStatus.label], but reading-aware: in a reading mode (manga/novel),
 * Watching reads as "Reading" and Plan to Watch as "Plan to Read" —
 * Completed/Paused/Dropped pass through unchanged. Display-only: the persisted
 * [WatchStatus.key] never changes, so cloud sync/backup are untouched.
 */
fun labelFor(s: WatchStatus, reading: Boolean): String {
    if (!reading) return s.label
    return when (s) {
        WatchStatus.WATCHING -> "Reading"
        WatchStatus.PLANNING -> "Plan to Read"
        WatchStatus.COMPLETED, WatchStatus.PAUSED, WatchStatus.DROPPED -> s.label
    }
}

/**
 * [WatchStatus.shortLabel], but reading-aware — the compact form used by the
 * My List status tabs, where "Plan to Read" is too wide. Only `watching`
 * needs a reading word ("Reading"); `planning` already reads fine as
 * "Planning" in both modes. Display-only, identical to [labelFor].
 */
fun shortLabelFor(s: WatchStatus, reading: Boolean): String {
    if (!reading) return s.shortLabel
    return when (s) {
        WatchStatus.WATCHING -> "Reading"
        WatchStatus.PLANNING,
        WatchStatus.COMPLETED,
        WatchStatus.PAUSED,
        WatchStatus.DROPPED,
        -> s.shortLabel
    }
}

/**
 * [WatchStatus.mal], but reading-aware: MyAnimeList's manga list uses
 * `reading` / `plan_to_read` instead of `watching` / `plan_to_watch` —
 * `completed` / `on_hold` / `dropped` are shared. Mirrors [labelFor].
 */
fun malStatusFor(s: WatchStatus, reading: Boolean): String {
    if (!reading) return s.mal
    return when (s) {
        WatchStatus.WATCHING -> "reading"
        WatchStatus.PLANNING -> "plan_to_read"
        WatchStatus.COMPLETED, WatchStatus.PAUSED, WatchStatus.DROPPED -> s.mal
    }
}

/** Parse a stored status name (null/unknown -> null). */
fun watchStatusFromName(name: String?): WatchStatus? {
    if (name == null) return null
    return WatchStatus.entries.firstOrNull { it.key == name }
}

/**
 * Map an AniList `MediaListStatus` to our [WatchStatus]. `REPEATING` counts as
 * watching.
 */
fun watchStatusFromAniList(status: String?): WatchStatus? = when (status) {
    "CURRENT", "REPEATING" -> WatchStatus.WATCHING
    "PLANNING" -> WatchStatus.PLANNING
    "COMPLETED" -> WatchStatus.COMPLETED
    "PAUSED" -> WatchStatus.PAUSED
    "DROPPED" -> WatchStatus.DROPPED
    else -> null
}
