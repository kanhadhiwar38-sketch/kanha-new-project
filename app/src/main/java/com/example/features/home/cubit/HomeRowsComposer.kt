/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/cubit/home_rows_composer.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home.cubit

import com.example.core.models.HomeRow
import com.example.core.models.HomeRowKind
import com.example.core.models.HomeSection
import com.example.core.models.LOCAL_CONTINUE_ROW_ID
import com.example.core.models.LocalContinueHomeRow
import com.example.core.models.MediaItem
import com.example.core.models.ProviderHomeRow
import com.example.core.models.STREAMING_SERVICES_ROW_ID
import com.example.core.models.StreamingServicesHomeRow
import com.example.core.models.isTrackerRowId
import com.example.core.models.trackerRowIdsFor
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZModeUiHooks
import com.example.core.zmode.ZmodeIds
import kotlin.random.Random

/** One parsed entry of a saved layout: a row id plus whether the user hid it. */
data class HomeRowEntry(
    val id: String,
    val hidden: Boolean,
) {
    override fun toString(): String = "${if (hidden) "!" else ""}$id"
}

fun parseRowEntry(stored: String): HomeRowEntry =
    if (stored.startsWith("!")) {
        HomeRowEntry(stored.substring(1), true)
    } else {
        HomeRowEntry(stored, false)
    }

fun encodeRowEntry(e: HomeRowEntry): String =
    if (e.hidden) "!${e.id}" else e.id

fun ZKind.toHomeRowKind(): HomeRowKind = when (this) {
    ZKind.ANIME -> HomeRowKind.ANIME
    ZKind.MANGA -> HomeRowKind.MANGA
    ZKind.NOVEL -> HomeRowKind.NOVEL
    ZKind.MOVIE -> HomeRowKind.MOVIE
    ZKind.TV -> HomeRowKind.TV
}

fun layoutKeyFor(
    sourceId: String,
    zModeOn: Boolean,
    browseKind: ZKind? = null,
    malPreferred: Boolean = false,
    simklPreferred: Boolean = false,
): String {
    if (!zModeOn || browseKind == null) return "source:$sourceId"
    val isVideo = browseKind == ZKind.MOVIE || browseKind == ZKind.TV
    val provider = if (isVideo) {
        if (simklPreferred) "simkl" else "tmdb"
    } else {
        if (malPreferred) "mal" else "anilist"
    }
    return "$provider::${browseKind.wireName}"
}

fun bindHomeRowsUiHooks() {
    ZModeUiHooks.layoutKeyFor = { sourceId, zModeOn, browseKind, malPreferred, simklPreferred ->
        layoutKeyFor(
            sourceId = sourceId,
            zModeOn = zModeOn,
            browseKind = browseKind,
            malPreferred = malPreferred,
            simklPreferred = simklPreferred,
        )
    }
}

fun streamingRailForLayout(layoutKey: String): Boolean = layoutKey.startsWith("tmdb::")

fun trackerRowsForKind(browseKind: ZKind?): Boolean = browseKind != null

fun providerRowSections(
    sections: List<HomeSection>,
    isTv: Boolean,
): List<HomeSection> {
    if (isTv || sections.size <= 1) return sections
    val firstId = sections.first().more?.sourceId ?: ""
    val firstRepeatsAsRow = firstId == "stremio" ||
        firstId.startsWith("ani:") ||
        firstId.startsWith("mihon:") ||
        firstId == ZmodeIds.SOURCE_ID
    return if (firstRepeatsAsRow) sections else sections.drop(1)
}

fun availableRowIds(
    rowSections: List<HomeSection>,
    withTrackerRows: Boolean,
    kind: ZKind? = null,
    withStreamingRail: Boolean = false,
): List<String> = buildList {
    add(LOCAL_CONTINUE_ROW_ID)
    if (withStreamingRail) add(STREAMING_SERVICES_ROW_ID)
    if (withTrackerRows) addAll(trackerRowIdsFor(kind?.toHomeRowKind()))
    for (s in rowSections) add("section:${s.title}")
}

fun defaultLayout(
    sectionIds: List<String>,
    withTrackerRows: Boolean,
    kind: ZKind? = null,
    withStreamingRail: Boolean = false,
): List<String> = buildList {
    add(LOCAL_CONTINUE_ROW_ID)
    if (withStreamingRail) add(STREAMING_SERVICES_ROW_ID)
    if (withTrackerRows) {
        for (id in trackerRowIdsFor(kind?.toHomeRowKind())) add("!$id")
    }
    addAll(sectionIds)
}

fun sanitizeLayout(stored: List<String>, available: List<String>): List<HomeRowEntry> {
    fun defaultHidden(id: String): Boolean = isTrackerRowId(id)
    val availableSet = available.toSet()
    val seen = LinkedHashSet<String>()
    val out = ArrayList<HomeRowEntry>()
    for (raw in stored) {
        val e = parseRowEntry(raw)
        if (!availableSet.contains(e.id) || !seen.add(e.id)) continue
        out.add(e)
    }
    val missing = available.filter { !seen.contains(it) }
    for (id in missing.filter { !it.startsWith("section:") }) {
        val precede = available.take(available.indexOf(id)).toSet()
        var at = 0
        for (i in out.indices.reversed()) {
            if (precede.contains(out[i].id)) {
                at = i + 1
                break
            }
        }
        out.add(at, HomeRowEntry(id, defaultHidden(id)))
    }
    for (id in missing.filter { it.startsWith("section:") }) {
        out.add(HomeRowEntry(id, defaultHidden(id)))
    }
    return out
}

fun mergeHomeRows(
    layout: List<HomeRowEntry>,
    rowSections: List<HomeSection>,
    trackerRows: List<HomeRow>,
): List<HomeRow> {
    val sectionsById = rowSections.associateBy { "section:${it.title}" }
    val trackersById = trackerRows.associateBy { it.id }
    val out = ArrayList<HomeRow>(layout.size)
    for (e in layout) {
        if (e.hidden) continue
        when {
            e.id == LOCAL_CONTINUE_ROW_ID -> out.add(LocalContinueHomeRow)
            e.id == STREAMING_SERVICES_ROW_ID -> out.add(StreamingServicesHomeRow)
            isTrackerRowId(e.id) -> trackersById[e.id]?.let { out.add(it) }
            else -> sectionsById[e.id]?.let { out.add(ProviderHomeRow(it)) }
        }
    }
    return out
}

fun stremioHeroItems(sections: List<HomeSection>): List<MediaItem> {
    val seen = LinkedHashSet<String>()
    val items = ArrayList<MediaItem>()
    for (section in sections) {
        for (item in section.items) {
            if (seen.add("${item.sourceId}:${item.id}")) {
                items.add(item)
            }
        }
    }
    items.shuffle(Random(0))
    return items.take(6)
}
