/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/prefs/list_sort.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.prefs

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.models.MediaItem
import java.util.Locale

/**
 * Temporary bridge contract for `MyListEntry` until
 * `lib/features/home/cubit/my_list_cubit.dart` is migrated.
 */
interface ListSortEntry {
    val item: MediaItem
    val score: Double?
    val updatedAtMs: Long?
}

/**
 * Exact Kotlin port of `ListSort` from `lib/core/prefs/list_sort.dart`.
 *
 * How a library list is ordered. Not every list offers every option — your
 * own saved list has no scores and no release timestamps, so [optionsFor] is
 * the source of truth for what a given list shows.
 */
enum class ListSort(val wireName: String) {
    /** Alphabetical. */
    TITLE("title"),

    /**
     * The order titles were saved in. Free: the local store already returns
     * items in insertion order, so this is today's behaviour with a name.
     */
    ADDED("added"),

    /** The user's score on a tracker. Tracker lists only. */
    SCORE("score"),

    /**
     * When the tracker last changed the entry. Tracker lists only — the own
     * list keeps no such timestamp.
     */
    UPDATED("updated"),
}

/**
 * Labels, worded for the field rather than a generic ascending/descending —
 * `"Z → A"` reads better than `"descending"` on a title.
 */
fun listSortLabel(s: ListSort): String = when (s) {
    ListSort.TITLE -> "Title"
    ListSort.ADDED -> "Recently added"
    ListSort.SCORE -> "Score"
    ListSort.UPDATED -> "Last updated"
}

fun listSortDirectionLabel(s: ListSort, desc: Boolean): String = when (s) {
    ListSort.TITLE -> if (desc) "Z → A" else "A → Z"
    ListSort.ADDED -> if (desc) "Newest first" else "Oldest first"
    ListSort.SCORE -> if (desc) "High → Low" else "Low → High"
    ListSort.UPDATED -> if (desc) "Recent first" else "Oldest first"
}

/** What a given list can honestly sort by. */
fun optionsFor(isMyList: Boolean): List<ListSort> = if (isMyList) {
    listOf(ListSort.ADDED, ListSort.TITLE)
} else {
    listOf(ListSort.SCORE, ListSort.UPDATED, ListSort.TITLE)
}

/**
 * The default for a list that hasn't been sorted before: your own list keeps
 * the order you built it in, a tracker list leads with your best-rated.
 */
fun defaultSortFor(isMyList: Boolean): ListSort =
    if (isMyList) ListSort.ADDED else ListSort.SCORE

/**
 * Returns a NEW list in the requested order.
 *
 * Never sorts in place and never writes anything: the saved list lives in
 * storage and is only ever reordered for display. Nothing here can lose or
 * reorder what's stored.
 */
fun <T : ListSortEntry> sortLibrary(
    src: List<T>,
    by: ListSort,
    desc: Boolean,
): List<T> {
    val out = ArrayList(src)
    when (by) {
        ListSort.ADDED -> {
            // By the recorded save date, oldest first — `desc` flips it to newest.
            // Entries saved before the date existed keep store order at the old end.
            val undated = out.filter { it.item.savedAtMs == null }
            val dated = out.filter { it.item.savedAtMs != null }
                .sortedBy { it.item.savedAtMs!! }
            val combined = undated + dated
            return if (desc) combined.asReversed() else combined
        }

        ListSort.TITLE -> {
            out.sortBy { it.item.title.lowercase(Locale.ROOT) }
            return if (desc) out.asReversed() else out
        }

        ListSort.UPDATED -> {
            // Entries with no date sink to the bottom either way:
            // "unknown" isn't "ancient".
            val dated = out.filter { it.updatedAtMs != null }
                .sortedByDescending { it.updatedAtMs!! }
            val undated = out.filter { it.updatedAtMs == null }
            return (if (desc) dated else dated.asReversed()) + undated
        }

        ListSort.SCORE -> {
            // Unscored titles sink to the bottom either way — a missing score is
            // "not rated", not "rated zero".
            out.sortWith { a, b ->
                val x = a.score
                val y = b.score
                when {
                    x == null && y == null -> 0
                    x == null -> 1
                    y == null -> -1
                    else -> y.compareTo(x) // high -> low before the reverse below
                }
            }
            if (!desc) {
                return out.asReversed().filter { it.score != null } +
                    out.filter { it.score == null }
            }
            return out
        }
    }
}

/**
 * Exact Kotlin port of `ListSortPrefs` from `lib/core/prefs/list_sort.dart`.
 *
 * Remembers the chosen sort. One setting shared by every list. Uses the
 * `ui_prefs` box that `AnimationPrefs` opens at boot.
 */
object ListSortPrefs {
    const val BOX_NAME = "ui_prefs"
    private const val BY_KEY = "libSortBy"
    private const val DESC_KEY = "libSortDesc"

    private val box: SafeBox?
        get() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    val sortBy: ListSort?
        get() {
            val name = box?.getString(BY_KEY) ?: return null
            return ListSort.entries.firstOrNull { it.wireName == name }
        }

    val descending: Boolean
        get() = (box?.get(DESC_KEY) as? Boolean) ?: true

    fun save(by: ListSort, desc: Boolean) {
        val b = box ?: return // box not open (tests) — the sort still works
        b.put(BY_KEY, by.wireName)
        b.put(DESC_KEY, desc)
    }
}
