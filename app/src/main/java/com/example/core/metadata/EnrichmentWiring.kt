/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/di/injector.dart (MetadataEnrichment wiring)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import com.example.core.anilist.AniListApi
import com.example.core.anilist.AniListStore
import com.example.core.zmode.SeasonChain
import okhttp3.OkHttpClient

/**
 * Builds [MetadataEnrichment] with its real AniList + season-chain gateways,
 * as Dart's injector does (`MetadataEnrichment(_anilist, ...)` with a lazily
 * kept `SeasonChain(_anilist, sl<EpisodeMetadataService>())`).
 *
 * The [AniListApi] reads the persisted AniList token from [AniListStore] on
 * every call: AniList 403s anonymous access, so reads authenticate whenever
 * the user has connected AniList, and still send the browser-like
 * Origin/Referer headers (see `AniListGraphql`) when they have not.
 *
 * [episodeMetadata] is the shared singleton — the chain's AniZip season
 * numbering must reuse its cache, not a second instance.
 */
fun createMetadataEnrichment(
    client: OkHttpClient,
    episodeMetadata: EpisodeMetadataService,
): MetadataEnrichment {
    val store = AniListStore()
    val api = AniListApi(client) { store.token }
    val chain = SeasonChain(api, episodeMetadata)
    return MetadataEnrichment(
        client = client,
        anilist = api.asEnrichmentGateway(),
        seasonChain = object : EnrichmentSeasonChainGateway {
            override suspend fun of(
                anilistId: Int,
                currentTitle: String,
                currentMalId: Int,
                currentCover: String?,
                currentEpisodes: Int?,
            ): List<EnrichmentSeasonEntry> = chain.of(
                anilistId = anilistId,
                currentTitle = currentTitle,
                currentMalId = currentMalId,
                currentCover = currentCover,
                currentEpisodes = currentEpisodes,
            ).map { entry ->
                EnrichmentSeasonEntry(
                    malId = entry.malId,
                    title = entry.title,
                    cover = entry.cover,
                    episodes = entry.episodes,
                    number = entry.number,
                    anilistId = entry.anilistId,
                    isCurrent = entry.isCurrent,
                )
            }
        },
    )
}
