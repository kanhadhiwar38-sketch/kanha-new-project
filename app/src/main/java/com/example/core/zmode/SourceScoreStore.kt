/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/source_score_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking

/**
 * Lifetime play count per source on this device, paired with `SourceHealthStore`
 * for Auto Resolve ranking.
 */
class SourceScoreStore private constructor(
    private val box: SafeBox,
) {
    companion object {
        const val BOX_NAME: String = "zmode_source_score"

        suspend fun open(): SourceScoreStore =
            SourceScoreStore(openBoxSafely(BOX_NAME))

        fun openBlocking(): SourceScoreStore =
            SourceScoreStore(openBoxSafelyBlocking(BOX_NAME))
    }

    fun plays(id: String): Int = (box[id] as? Number)?.toInt() ?: 0

    fun bump(id: String) {
        box.put(id, plays(id) + 1)
    }

    fun clear() {
        box.clear()
    }
}
