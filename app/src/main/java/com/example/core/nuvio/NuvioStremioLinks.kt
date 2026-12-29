/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/nuvio/nuvio_stremio_links.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import com.example.core.di.sl
import com.example.core.metadata.tmdbFromFind
import com.example.core.models.VideoSource
import okhttp3.OkHttpClient

/** Minimal installation descriptor for Nuvio rows inside Stremio link sheets. */
data class NuvioStremioInstallationDescriptor(
    val id: String,
    val name: String,
)

/** Hooks wired by `TmdbCatalogue` once `lib/core/zmode/` lands. */
object NuvioStremioLinksHooks {
    @Volatile
    var tmdbFindByImdb: (suspend (imdbId: String) -> Map<String, Any?>?)? = null
}

val nuvioLinksAvailable: Boolean
    get() = sl.isRegistered<NuvioManager>() &&
        sl.get<NuvioManager>().hasEnabledScrapers &&
        sl.get<NuvioManager>().enableInStremioMode &&
        sl.isRegistered<NuvioProvider>()

suspend fun nuvioLinkQuery(
    ref: NuvioStremioRef,
    hints: StremioNuvioHints?,
): NuvioQuery? {
    val http = sl.getOrNull<OkHttpClient>()
    return resolveNuvioQueryForStremio(
        ref = ref,
        hints = hints,
        animeLookup = http?.let(::nuvioAnimeLookup),
        imdbToTmdb = { imdbId ->
            val found = NuvioStremioLinksHooks.tmdbFindByImdb?.invoke(imdbId)
            tmdbFromFind(found)?.id
        },
    )
}

/**
 * One group per repo when "Group Plugins by Repository" is on, otherwise one
 * group per enabled plugin.
 */
fun nuvioLinkInstallationDescriptors(): List<NuvioStremioInstallationDescriptor> {
    val manager = sl.get<NuvioManager>()
    val grouped = manager.groupByRepo
    val found = if (grouped) {
        manager.repos
            .filter { repo -> manager.hasTarget(nuvioRepoSourceId(repo.manifestUrl)) }
            .map { repo ->
                NuvioStremioInstallationDescriptor(
                    id = nuvioRepoSourceId(repo.manifestUrl),
                    name = repo.name,
                )
            }
    } else {
        manager.scrapers
            .filter { scraper -> manager.hasTarget(nuvioScraperSourceId(scraper.uid)) }
            .map { scraper ->
                NuvioStremioInstallationDescriptor(
                    id = nuvioScraperSourceId(scraper.uid),
                    name = scraper.name,
                )
            }
    }
    return found.ifEmpty {
        listOf(
            NuvioStremioInstallationDescriptor(
                id = K_NUVIO_SOURCE_ID,
                name = sl.get<NuvioProvider>().displayName,
            ),
        )
    }
}

suspend fun nuvioLinkVideoSources(
    query: NuvioQuery,
    cancel: NuvioCancelToken,
    target: String? = null,
): List<VideoSource> =
    sl.get<NuvioProvider>().getLinkSheetSources(query, cancel, target = target)
