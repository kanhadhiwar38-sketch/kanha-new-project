/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/browse_sources_list.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.locale.appStrings
import com.example.core.playback.PinnedSources
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SourceIconTile
import com.example.core.ui.SourcePickerRow
import com.example.core.ui.categorizedSources
import com.example.core.ui.sourceRowName
import java.util.Locale

/**
 * Restricts [BrowseSourcesList] to one kind-tab's buckets. Streaming = anime
 * + movies combined (they're one playback pool); Manga and Novel map to their
 * own buckets. Null (the default) shows every bucket.
 */
enum class SourceListKind { STREAMING, MANGA, NOVEL }

/** One source row as the buckets describe it. */
typealias SourceRow = SourcePickerRow

/**
 * Move pinned sources into a single group at the top, in pin order.
 *
 * One group across every category, the same shape the source switcher uses —
 * these two screens list the same sources and should not disagree about where
 * a pinned one lives. Pin order rather than alphabetical: the list is the
 * user's own arrangement. Pinned rows leave their category so nothing is
 * listed twice, and a category emptied by that is dropped.
 *
 * Pure so the ordering can be tested without storage or a widget tree.
 */
fun groupWithPinned(
    groups: List<Pair<String, List<SourceRow>>>,
    pinnedIds: List<String>,
    pinnedLabel: String,
): List<Pair<String, List<SourceRow>>> {
    val visible = groups.flatMap { it.second }
    val pinned = pinnedIds.flatMap { id -> visible.filter { it.id == id } }
    val pinnedSet = pinned.mapTo(mutableSetOf()) { it.id }
    return buildList {
        if (pinned.isNotEmpty()) add(pinnedLabel to pinned)
        for ((title, rows) in groups) {
            add(title to rows.filter { it.id !in pinnedSet })
        }
    }.filter { it.second.isNotEmpty() }
}

/**
 * The A-Z bucket a source files under. '#' covers anything that does not
 * start with a letter, the way a launcher does.
 *
 * Shared by the sort and the rail ON PURPOSE. When they disagreed, sources
 * whose name starts with an emoji bucketed as '#' but sorted after 'z'.
 */
fun sourceInitial(label: String): String {
    val name = sourceRowName(label).trim()
    if (name.isEmpty()) return "#"
    val c = name.first().uppercaseChar()
    return if (c in 'A'..'Z') c.toString() else "#"
}

/** Bucket first, then the name — so every bucket is one contiguous run. */
private fun sourceSortKey(label: String): String =
    "${sourceInitial(label)}${sourceRowName(label).lowercase(Locale.ROOT)}"

/**
 * "Which source do you want to browse?" — the idle state of Search's Sources
 * scope, and the way into one source's own catalogue.
 *
 * Reads [categorizedSources] (the same function the Home switcher uses)
 * rather than SourceRepository.loadedSources, which narrows by language
 * preference: right for a search fan-out, wrong for a list that claims to
 * show what you have installed.
 *
 * [query] filters the rows by source name (label, and repo tag when present)
 * — case-insensitive substring, empty = show everything. This narrows which
 * installed sources are listed; it never touches content search.
 */
@Composable
fun BrowseSourcesList(
    onBrowse: (sourceId: String, name: String) -> Unit,
    query: String = "",
    kind: SourceListKind? = null,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val pinnedIds by PinnedSources.notifier.collectAsState()

    val groups = remember(query, kind, pinnedIds, l10n) {
        val buckets = categorizedSources()
        val all = buildList {
            when (kind) {
                SourceListKind.STREAMING -> {
                    if (buckets.anime.isNotEmpty()) add(l10n.anime to buckets.anime)
                    if (buckets.movies.isNotEmpty()) {
                        add(l10n.moviesSeries to buckets.movies)
                    }
                    if (buckets.nsfw.isNotEmpty()) add(l10n.nsfw to buckets.nsfw)
                }
                SourceListKind.MANGA -> {
                    if (buckets.manga.isNotEmpty()) {
                        // TODO(l10n): no plain "Manga" field in appStrings yet;
                        // literal fallback (Dart contentModeLabel).
                        add("Manga" to buckets.manga)
                    }
                }
                SourceListKind.NOVEL -> {
                    if (buckets.novel.isNotEmpty()) {
                        // TODO(l10n): no plain "Novel" field in appStrings yet;
                        // literal fallback (Dart contentModeLabel).
                        add("Novel" to buckets.novel)
                    }
                }
                null -> {
                    if (buckets.anime.isNotEmpty()) add(l10n.anime to buckets.anime)
                    if (buckets.movies.isNotEmpty()) {
                        add(l10n.moviesSeries to buckets.movies)
                    }
                    if (buckets.nsfw.isNotEmpty()) add(l10n.nsfw to buckets.nsfw)
                    if (buckets.manga.isNotEmpty()) add("Manga" to buckets.manga)
                    if (buckets.novel.isNotEmpty()) add("Novel" to buckets.novel)
                }
            }
        }
        val q = query.trim().lowercase(Locale.ROOT)
        val filtered = if (q.isEmpty()) {
            all
        } else {
            all.map { (title, rows) ->
                title to rows.filter { row ->
                    row.label.lowercase(Locale.ROOT).contains(q) ||
                        (row.repo?.lowercase(Locale.ROOT)?.contains(q) == true)
                }
            }.filter { it.second.isNotEmpty() }
        }
        val sorted = filtered.map { (title, rows) ->
            title to rows.sortedBy { sourceSortKey(it.label) }
        }
        groupWithPinned(sorted, pinnedIds, l10n.pinned)
    }

    if (groups.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = l10n.noSourcesInstalled,
                style = AppText.headline,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        for ((title, rows) in groups) {
            item(key = "group-$title") {
                Text(
                    text = title.uppercase(),
                    style = AppText.overline.copy(color = AppColors.textTertiary),
                    modifier = Modifier.padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 18.dp,
                        bottom = 8.dp,
                    ),
                )
            }
            items(rows.size, key = { "$title-${rows[it].id}" }) { i ->
                val row = rows[i]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onBrowse(row.id, sourceRowName(row.label)) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SourceIconTile(
                        name = sourceRowName(row.label),
                        icon = row.icon,
                        size = 40.dp,
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sourceRowName(row.label),
                            style = AppText.body.copy(color = AppColors.textPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val repo = row.repo
                        if (!repo.isNullOrEmpty()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = repo,
                                style = AppText.caption.copy(
                                    color = AppColors.textTertiary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = "›",
                        style = AppText.headline.copy(color = AppColors.textTertiary),
                    )
                }
            }
        }
    }
}
