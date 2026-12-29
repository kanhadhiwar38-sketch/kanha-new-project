/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/home_rows_slivers.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import com.example.core.models.HomeRow
import com.example.core.models.LocalContinueHomeRow

/**
 * Emits reactive Continue rows and keyed standard rows inside a [LazyColumn]
 * [LazyListScope], preserving stable per-row keys across duplicate ids.
 */
fun LazyListScope.homeRowsSlivers(
    rows: List<HomeRow>,
    rowBuilder: @Composable (HomeRow) -> Unit,
    continueBuilder: @Composable () -> Unit,
    keyPrefix: String = "",
) {
    val occurrences = HashMap<String, Int>()
    for (row in rows) {
        val index = occurrences.getOrDefault(row.id, 0)
        occurrences[row.id] = index + 1
        // keyPrefix carries the browse kind so a same-titled section from
        // another mode never reuses this slot's remembered row state.
        val itemKey = "home_row:$keyPrefix:${row.id}:$index"
        if (row is LocalContinueHomeRow) {
            item(key = itemKey, contentType = "continue_row") {
                continueBuilder()
            }
        } else {
            item(key = itemKey, contentType = "home_row") {
                rowBuilder(row)
            }
        }
    }
}
