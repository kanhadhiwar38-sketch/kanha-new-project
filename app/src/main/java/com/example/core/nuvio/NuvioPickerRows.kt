/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/nuvio/nuvio_picker_rows.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import com.example.core.di.sl

enum class NuvioCanonicalKind {
    MOVIE,
    TV,
    ANIME,
    OTHER,
}

interface NuvioCanonicalTitleRef {
    val kind: NuvioCanonicalKind
    val id: String
}

data class NuvioPickerRow(
    val id: String,
    val label: String,
    val repo: String? = null,
    val icon: String? = null,
)

fun nuvioPickerRows(title: NuvioCanonicalTitleRef?): List<NuvioPickerRow> {
    if (title == null || !sl.isRegistered<NuvioManager>()) return emptyList()
    val eligible = title.kind == NuvioCanonicalKind.MOVIE ||
        title.kind == NuvioCanonicalKind.TV ||
        (title.kind == NuvioCanonicalKind.ANIME && isNuvioAnimeId(title.id))
    if (!eligible) return emptyList()

    val manager = sl.get<NuvioManager>()
    if (!manager.hasEnabledScrapers) return emptyList()

    val out = ArrayList<NuvioPickerRow>()
    for (repo in manager.repos) {
        if (!manager.hasTarget(nuvioRepoSourceId(repo.manifestUrl))) continue
        for (scraper in manager.scrapers) {
            if (scraper.repoUrl == repo.manifestUrl &&
                manager.hasTarget(nuvioScraperSourceId(scraper.uid))
            ) {
                out.add(
                    NuvioPickerRow(
                        id = nuvioScraperSourceId(scraper.uid),
                        label = scraper.name,
                        repo = repo.name,
                        icon = scraper.logo,
                    ),
                )
            }
        }
    }
    return out
}
