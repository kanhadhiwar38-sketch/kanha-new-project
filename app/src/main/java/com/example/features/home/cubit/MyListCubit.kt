/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/cubit/my_list_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home.cubit

import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.playback.ListStatusStore
import com.example.core.playback.MyListStore
import com.example.core.playback.SeriesCoverMode
import com.example.core.playback.SeriesGroup
import com.example.core.playback.SeriesGroupStore
import com.example.core.prefs.ListSortEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

open class MyListEntry(
    override val item: MediaItem,
    val status: WatchStatus?,
    val progress: Int? = null,
    override val score: Double? = null,
    override val updatedAtMs: Long? = null,
    val customLists: List<String> = emptyList(),
    val isPrivate: Boolean = false,
    val tmdbIsTv: Boolean = false,
    val totalEpisodes: Int? = null,
    val nextAiringEpisode: Int? = null,
    val isUnreleased: Boolean = false,
) : ListSortEntry

class SeriesCardEntry(
    val group: SeriesGroup,
    val memberItems: List<MediaItem>,
    displayItem: MediaItem,
    status: WatchStatus?,
) : MyListEntry(item = displayItem, status = status)

private fun releasedOf(e: MyListEntry): Int? {
    val released = e.nextAiringEpisode?.minus(1) ?: e.totalEpisodes
    return if (released == null || released <= 0) null else released
}

fun behindCount(e: MyListEntry): Int? {
    if (e.item.type == ProviderType.MOVIE && !e.tmdbIsTv) return null
    val released = releasedOf(e) ?: return null
    val behind = released - (e.progress ?: 0)
    return if (behind > 0) behind else null
}

fun behindLabel(e: MyListEntry, soonText: String = "Soon"): String? {
    if (e.item.type == ProviderType.MOVIE && !e.tmdbIsTv) return null
    val released = releasedOf(e) ?: return if (e.isUnreleased) soonText else null
    val watched = e.progress ?: 0
    if (watched <= 0) return "0/$released"
    val behind = released - watched
    return if (behind > 0) "$behind/$released" else "$released/$released"
}

class MyListCubit(
    private val store: MyListStore,
    private val statusStore: ListStatusStore,
    private val seriesStore: SeriesGroupStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow<List<MyListEntry>>(emptyList())
    val state: StateFlow<List<MyListEntry>> = _state.asStateFlow()

    @Volatile
    private var isClosed = false

    init {
        scope.launch { store.revision.collect { reload() } }
        scope.launch { statusStore.revision.collect { reload() } }
        scope.launch { seriesStore.revision.collect { reload() } }
        reload()
    }

    fun reload() {
        if (isClosed) return
        val flat = store.all().map { m -> MyListEntry(m, statusStore.statusOf(m)) }
        val next = collapseGroups(flat)
        if (unchanged(_state.value, next)) return
        _state.value = next
    }

    private fun collapseGroups(flat: List<MyListEntry>): List<MyListEntry> {
        val groups = seriesStore.all()
        if (groups.isEmpty()) return flat
        val byKey = flat.associateBy { "${it.item.sourceId}::${it.item.id}" }
        val groupByKey = LinkedHashMap<String, SeriesGroup>()
        for (g in groups.asReversed()) {
            for (k in g.memberKeys) {
                groupByKey[k] = g
            }
        }
        val consumed = HashSet<String>()
        val out = ArrayList<MyListEntry>(flat.size)
        for (e in flat) {
            val key = "${e.item.sourceId}::${e.item.id}"
            if (consumed.contains(key)) continue
            val group = groupByKey[key]
            if (group == null) {
                out.add(e)
                continue
            }
            val memberEntries = group.memberKeys.mapNotNull { byKey[it] }
            if (memberEntries.isEmpty()) continue
            consumed.addAll(group.memberKeys)
            val cover = when (group.coverMode) {
                SeriesCoverMode.ENTRY -> byKey[group.coverMemberKey]?.item ?: memberEntries.first().item
                SeriesCoverMode.CUSTOM -> memberEntries.first().item
                SeriesCoverMode.AUTO -> memberEntries.first().item
            }
            val latest = memberEntries.maxBy { entry ->
                entry.updatedAtMs ?: entry.item.savedAtMs ?: 0L
            }
            out.add(
                SeriesCardEntry(
                    group = group,
                    memberItems = memberEntries.map { it.item },
                    displayItem = cover.copy(title = group.title),
                    status = latest.status,
                ),
            )
        }
        return out
    }

    fun close() {
        isClosed = true
        scope.cancel()
    }

    companion object {
        private fun unchanged(a: List<MyListEntry>, b: List<MyListEntry>): Boolean {
            if (a.size != b.size) return false
            for (i in a.indices) {
                val x = a[i]
                val y = b[i]
                if ((x is SeriesCardEntry) != (y is SeriesCardEntry)) return false
                if (x is SeriesCardEntry && y is SeriesCardEntry) {
                    if (x.group.id != y.group.id ||
                        x.group.title != y.group.title ||
                        x.group.coverMode != y.group.coverMode ||
                        x.group.coverMemberKey != y.group.coverMemberKey ||
                        x.memberItems.size != y.memberItems.size ||
                        x.group.memberKeys != y.group.memberKeys
                    ) {
                        return false
                    }
                }
                if (x.item.url != y.item.url ||
                    x.item.savedAtMs != y.item.savedAtMs ||
                    x.status != y.status
                ) {
                    return false
                }
            }
            return true
        }
    }
}
