/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/cubit/tracker_home_rows.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home.cubit

import com.example.core.models.HomeRow
import com.example.core.models.NewEpisodesHomeRow
import com.example.core.models.ProviderType
import com.example.core.models.TrackerContinueHomeRow
import com.example.core.models.TrackerListHomeRow
import com.example.core.models.WatchStatus
import com.example.core.models.trackerListRowStatuses
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.TrackerListItem
import com.example.core.tracker.trackerSupportsVideo
import com.example.core.zmode.ZKind

fun pickHomeTracker(
    hub: TrackerHub,
    kind: ZKind,
    preferred: String? = null,
): Tracker? {
    for (t in hub.trackers) {
        if (!t.isConnected || !trackerServesKind(t, kind)) continue
        if (preferred == null || t.displayName == preferred) return t
    }
    return null
}

fun trackerServesKind(t: Tracker, kind: ZKind): Boolean = when (kind) {
    ZKind.ANIME -> trackerSupportsVideo(t)
    ZKind.MANGA, ZKind.NOVEL -> t.supportsReading
    ZKind.MOVIE, ZKind.TV -> t.displayName == "Simkl"
}

fun itemMatchesKind(e: TrackerListItem, kind: ZKind): Boolean = when (kind) {
    ZKind.ANIME -> e.item.type == ProviderType.ANIME
    ZKind.MANGA -> e.item.type == ProviderType.MANGA
    ZKind.NOVEL -> e.item.type == ProviderType.NOVEL
    ZKind.MOVIE, ZKind.TV -> e.item.type == ProviderType.MOVIE
}

fun releasedCount(e: TrackerListItem): Int =
    e.nextAiringEpisode?.minus(1) ?: (e.totalEpisodes ?: 0)

fun hasNewEpisode(e: TrackerListItem, kind: ZKind): Boolean {
    if (kind == ZKind.MANGA || kind == ZKind.NOVEL) return false
    if (releasedCount(e) <= (e.progress ?: 0)) return false
    if (kind == ZKind.MOVIE || kind == ZKind.TV) return e.item.tmdbIsTv
    return true
}

fun buildTrackerHomeRows(
    trackerName: String,
    library: List<TrackerListItem>,
    kind: ZKind,
): List<HomeRow> {
    val byStatus = LinkedHashMap<WatchStatus, MutableList<TrackerListItem>>()
    for (e in library) {
        if (!itemMatchesKind(e, kind)) continue
        byStatus.getOrPut(e.status) { ArrayList() }.add(e)
    }
    val watching = (byStatus[WatchStatus.WATCHING].orEmpty())
        .sortedByDescending { it.updatedAtMs ?: 0L }

    val rows = ArrayList<HomeRow>()
    val continueItems = watching.filter { (it.progress ?: 0) > 0 }
    if (continueItems.isNotEmpty()) {
        rows.add(TrackerContinueHomeRow(items = continueItems, trackerName = trackerName))
    }
    val fresh = watching.filter { hasNewEpisode(it, kind) }
    if (fresh.isNotEmpty()) {
        rows.add(NewEpisodesHomeRow(items = fresh, trackerName = trackerName))
    }
    for (s in trackerListRowStatuses) {
        val items = byStatus[s]
        if (!items.isNullOrEmpty()) {
            rows.add(TrackerListHomeRow(status = s, items = items, trackerName = trackerName))
        }
    }
    return rows
}
