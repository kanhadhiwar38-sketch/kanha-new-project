/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/library_filter.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.mode.ContentMode
import com.example.core.models.WatchStatus
import com.example.core.playback.CategoryStore
import com.example.core.profiles.kDefaultProfileId
import com.example.core.profiles.profileScopedKey
import com.example.core.tracker.Tracker
import com.example.core.tracker.trackerSupportsVideo
import com.example.core.ui.AnimationPrefs
import com.example.features.home.cubit.MyListEntry
import kotlin.random.Random

fun libraryKindsForTracker(tracker: Tracker?): List<ContentMode> = buildList {
    for (mode in ContentMode.entries) {
        if (tracker == null ||
            (if (mode.isReading) tracker.supportsReading else trackerSupportsVideo(tracker))
        ) {
            add(mode)
        }
    }
}

fun libraryKindForTracker(tracker: Tracker?, preferred: ContentMode): ContentMode {
    val kinds = libraryKindsForTracker(tracker)
    return if (preferred in kinds) preferred else kinds.first()
}

/**
 * Picks one entry from the already-filtered library view, or null when empty.
 */
fun <T> pickRandomLibraryEntry(entries: List<T>, random: Random = Random.Default): T? {
    if (entries.isEmpty()) return null
    return entries[random.nextInt(entries.size)]
}

/** Fixed tab order matching the phone My List screen. */
val libraryStatusTabOrder: List<WatchStatus> = listOf(
    WatchStatus.WATCHING,
    WatchStatus.PLANNING,
    WatchStatus.COMPLETED,
    WatchStatus.PAUSED,
    WatchStatus.DROPPED,
)

/** Statuses that actually have at least one entry, in [libraryStatusTabOrder]. */
fun presentLibraryStatuses(entries: List<MyListEntry>): List<WatchStatus> =
    libraryStatusTabOrder.filter { s -> entries.any { it.status == s } }

/** Filter a library list the same way the phone tabs do. */
fun filterLibraryEntries(
    entries: List<MyListEntry>,
    status: WatchStatus? = null,
    customList: String? = null,
    inCategory: ((MyListEntry) -> Boolean)? = null,
): List<MyListEntry> = entries.filter { e ->
    (status == null || e.status == status) &&
        (customList == null || customList in e.customLists) &&
        (inCategory == null || inCategory(e))
}

/**
 * Reuses category counts across layout changes without retaining another
 * profile's assignments or stale list/category data.
 */
class LibraryCategoryCounts(private val store: CategoryStore) {
    private var profile: String? = null
    private var revision: Int? = null
    private var lastEntries: List<MyListEntry>? = null
    private val byKind = HashMap<ContentMode, Map<String, Int>>()
    private val totals = HashMap<String, Int>()

    private fun syncScope() {
        val currentProfile = store.profileId
        val currentRevision = store.revision.value
        if (currentProfile == profile && currentRevision == revision) return
        profile = currentProfile
        revision = currentRevision
        byKind.clear()
        totals.clear()
    }

    fun forEntries(entries: List<MyListEntry>, kind: ContentMode): Map<String, Int> {
        syncScope()
        if (entries !== lastEntries) {
            lastEntries = entries
            byKind.clear()
        }
        return byKind.getOrPut(kind) {
            val counts = LinkedHashMap<String, Int>()
            for (entry in entries) {
                if (!kind.matchesProvider(entry.item.type)) continue
                for (id in store.categoriesOf(entry.item)) {
                    counts[id] = (counts[id] ?: 0) + 1
                }
            }
            counts.toMap()
        }
    }

    fun total(categoryId: String): Int {
        syncScope()
        return totals.getOrPut(categoryId) { store.countIn(categoryId) }
    }
}

/**
 * Default tab order: Watching leads, then All, until the user arranges their tabs.
 */
val defaultLibraryTabIds: List<String> = listOf(
    "status:watching",
    "all",
    "status:planning",
    "status:completed",
    "status:paused",
    "status:dropped",
)

/**
 * The user's saved tab order kept in `ui_prefs`.
 */
object LibraryTabPrefs {
    private const val KEY = "libTabOrder"

    private val box: SafeBox?
        get() = if (isBoxOpen(AnimationPrefs.BOX_NAME)) {
            openBoxSafelyBlocking(AnimationPrefs.BOX_NAME)
        } else {
            null
        }

    fun order(profileId: String = kDefaultProfileId): List<String> {
        val ownOrder = box?.get(profileScopedKey(profileId, KEY)) as? List<*>
        val rawSaved = ownOrder ?: (box?.get(KEY) as? List<*>) ?: emptyList<Any?>()
        val saved = LinkedHashSet<String>()
        for (item in rawSaved) {
            if (item is String &&
                (item in defaultLibraryTabIds || (ownOrder != null && item.startsWith("cat:")))
            ) {
                saved.add(item)
            }
        }
        val out = ArrayList<String>(saved.size + defaultLibraryTabIds.size)
        out.addAll(saved)
        for (id in defaultLibraryTabIds) {
            if (id !in saved) out.add(id)
        }
        return out
    }

    /** Replaces the visible slots while preserving tabs hidden in another mode. */
    fun save(ids: List<String>, profileId: String = kDefaultProfileId) {
        val visible = ids.toSet()
        var index = 0
        val merged = buildList {
            for (id in order(profileId = profileId)) {
                if (id in visible) {
                    add(ids[index++])
                } else {
                    add(id)
                }
            }
            if (index < ids.size) {
                addAll(ids.subList(index, ids.size))
            }
        }
        box?.put(profileScopedKey(profileId, KEY), merged)
    }
}

/** Applies the saved order, followed by tabs the user hasn't arranged yet. */
fun <T> orderLibraryTabs(
    tabs: List<T>,
    idOf: (T) -> String,
    profileId: String = kDefaultProfileId,
): List<T> {
    val order = LibraryTabPrefs.order(profileId = profileId)
    val orderIndex = order.withIndex().associate { it.value to it.index }
    val head = tabs.filter { idOf(it) in orderIndex }
        .sortedBy { orderIndex[idOf(it)] ?: Int.MAX_VALUE }
    val tail = tabs.filter { idOf(it) !in orderIndex }
    return head + tail
}
