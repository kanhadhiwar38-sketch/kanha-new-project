/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/zmode_source_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Explicit global per-kind source override and last-good hint for Z Mode titles.
 */
class ZSourcePrefs private constructor(
    private val box: SafeBox,
) {
    companion object {
        const val BOX_NAME: String = "zmode_source"

        suspend fun open(): ZSourcePrefs =
            ZSourcePrefs(openBoxSafely(BOX_NAME))

        fun openBlocking(): ZSourcePrefs =
            ZSourcePrefs(openBoxSafelyBlocking(BOX_NAME))

        fun bucketOf(kind: ZKind): String = when (kind) {
            ZKind.MANGA -> "manga"
            ZKind.NOVEL -> "novel"
            else -> "video"
        }
    }

    fun get(kind: ZKind): String? {
        val v = box.getString(bucketOf(kind))?.trim()
        return if (v.isNullOrEmpty()) null else v
    }

    fun set(kind: ZKind, sourceId: String) {
        box.put(bucketOf(kind), sourceId)
    }

    fun clear(kind: ZKind) {
        box.delete(bucketOf(kind))
    }

    private fun lastGoodKey(kind: ZKind): String = "lastGood:${bucketOf(kind)}"

    fun lastGood(kind: ZKind): String? {
        val v = box.getString(lastGoodKey(kind))?.trim()
        return if (v.isNullOrEmpty()) null else v
    }

    fun rememberLastGood(kind: ZKind, sourceId: String) {
        box.put(lastGoodKey(kind), sourceId)
    }

    fun clearLastGood(kind: ZKind) {
        box.delete(lastGoodKey(kind))
    }
}
