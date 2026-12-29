/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/chapter_nav.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import com.example.core.models.Episode
import com.example.core.models.scanlatorLabel
import kotlin.math.truncate

/**
 * The chapter to move to from [from], one step in [step] (+1 next, -1 prev).
 *
 * A source with several scanlation groups lists every group's release in one
 * flat list, so the neighbouring ROW is usually the same chapter again from
 * another group. Stepping by position therefore sent a reader from group A's
 * chapter 1 to group B's chapter 1 instead of onward to chapter 2.
 *
 * So: stay with the group being read. When that group has nothing further,
 * move to the nearest chapter whose NUMBER is actually further on, whoever
 * released it — a group that stops at 10 should hand over to someone else's
 * 11, never back to their 1.
 *
 * Returns `null` at the true end. Position is only used when the source gives
 * no chapter numbers at all, which is the one case where there is nothing
 * better to go on.
 */
fun adjacentChapterIndex(
    chapters: List<Episode>,
    from: Int,
    step: Int,
): Int? {
    if (from < 0 || from >= chapters.size || step == 0) return null
    val current = chapters[from]
    val group = scanlatorLabel(current.scanlator)
    var i = from + step
    while (i in chapters.indices) {
        if (scanlatorLabel(chapters[i].scanlator) == group) return i
        i += step
    }
    val n = current.number
    if (n != null) {
        var j = from + step
        while (j in chapters.indices) {
            val m = chapters[j].number
            if (m != null && (if (step > 0) m > n else m < n)) {
                return j
            }
            j += step
        }
        // Numbered, and nothing further in that direction — this really is the end.
        return null
    }
    val next = from + step
    return if (next in chapters.indices) next else null
}

private fun formatChapterNum(n: Double): String =
    if (truncate(n) == n) n.toInt().toString() else n.toString()

/**
 * What to call the chapter at [index] on screen.
 *
 * Not the row position: a source with several scanlation groups lists every
 * chapter once per group, so row 3 of a two-group list is chapter 2, and
 * counting rows printed "ch 3". Use the number the source gave. The position
 * is only a fallback for a source that numbers nothing.
 */
fun chapterNumberLabel(chapters: List<Episode>, index: Int): String {
    if (index !in chapters.indices) return "${index + 1}"
    val n = chapters[index].number ?: return "${index + 1}"
    return formatChapterNum(n)
}

/**
 * The total to print beside it. Same reason: a two-group list holds twice as
 * many rows as the show has chapters, so the row count reads as double.
 */
fun chapterCountLabel(chapters: List<Episode>): String {
    var highest = 0.0
    var numbered = false
    for (c in chapters) {
        val n = c.number ?: continue
        numbered = true
        if (n > highest) highest = n
    }
    if (!numbered) return "${chapters.size}"
    return formatChapterNum(highest)
}
