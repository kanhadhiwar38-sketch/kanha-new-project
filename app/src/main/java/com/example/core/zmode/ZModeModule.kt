/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/zmode_module.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.di.ServiceLocator
import com.example.core.di.sl
import com.example.core.metadata.StreamingProvidersService
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.mode.sourceIdMatchesContentMode
import com.example.core.nuvio.isNuvioId
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.SourceHealthStore
import com.example.core.profiles.ViewerProfileStore
import com.example.core.repository.CatalogueRepository
import com.example.core.repository.CatalogueRouter
import com.example.core.repository.LoadedSource
import com.example.core.repository.SourceRepository
import com.example.core.schedule.ComingSoonHooks
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * Runtime hooks connecting ZMode metadata catalogues and home layouts to
 * UI-layer preferences and region providers once `core/ui` and `features/home`
 * finish migrating.
 */
object ZModeUiHooks {
    @Volatile
    var streamingRegion: () -> String = {
        Locale.getDefault().country.ifEmpty { "US" }
    }

    /** Returns `(animeSourceIds, movieSourceIds)` declared by installed registries. */
    @Volatile
    var categorizedSourceIds: () -> Pair<Set<String>, Set<String>> = {
        emptySet<String>() to emptySet()
    }

    /** Mirrors `layoutKeyFor` in `lib/features/home/cubit/home_rows_composer.dart`. */
    @Volatile
    var layoutKeyFor: (
        sourceId: String,
        zModeOn: Boolean,
        browseKind: ZKind?,
        malPreferred: Boolean,
        simklPreferred: Boolean,
    ) -> String = { sourceId, zModeOn, browseKind, malPreferred, simklPreferred ->
        if (!zModeOn || browseKind == null) {
            "source:$sourceId"
        } else {
            val isVideo = browseKind == ZKind.MOVIE || browseKind == ZKind.TV
            val provider = if (isVideo) {
                if (simklPreferred) "simkl" else "tmdb"
            } else {
                if (malPreferred) "mal" else "anilist"
            }
            "$provider::${browseKind.wireName}"
        }
    }

    @Volatile
    var onToast: ((String) -> Unit)? = null
}

/**
 * Wires Zangetsu Mode into [sl]. Called once from `initDependencies`, after
 * `SourceRepository` and `ContentModeCubit`.
 */
suspend fun registerZangetsuMode(
    locator: ServiceLocator = sl,
    client: OkHttpClient = locator.get(),
) {
    ZmodeIds.bindCoreHooks()
    ComingSoonHooks.rememberSimklId = SimklCatalogue::rememberSimklId

    val matchStore = MatchStore.open()
    locator.registerSingleton(matchStore)

    val sourcePrefs = ZSourcePrefs.open()
    locator.registerSingleton(sourcePrefs)

    val sourceOrderPrefs = SourceOrderPrefs.open()
    locator.registerSingleton(sourceOrderPrefs)

    locator.registerSingleton(
        SourceMatcher(
            sources = locator.get<SourceRepository>(),
            store = matchStore,
            prefs = sourcePrefs,
            candidates = ::orderedCandidates,
            sweepCandidates = ::sweepList,
        ),
    )

    val providerPrefs = MetadataProviderPrefs.open()
    locator.registerSingleton(providerPrefs)

    val tmdbGet = TmdbCatalogue.okHttpGet(client)
    locator.registerLazySingleton(
        factory = { StreamingProvidersService(tmdbGet) },
    )

    val repo = MetadataRepository(
        anilist = AniListCatalogue(
            gql = AniListCatalogue.okHttpGql(client),
            adultAllowed = {
                val pb = locator.getOrNull<PlaybackPrefs>()?.adultMetadata == true
                val vp = locator.getOrNull<ViewerProfileStore>()?.adultMetadataAllowed != false
                pb && vp
            },
        ),
        tmdb = TmdbCatalogue(tmdbGet),
        searchCandidates = ::sweepCandidates,
        mal = MalCatalogue(client),
        simkl = SimklCatalogue(client),
        providerPrefs = providerPrefs,
        onProviderFallback = { name ->
            ZModeUiHooks.onToast?.invoke("Showing results from $name")
        },
        sources = locator.get(),
        matcher = locator.get(),
        matchStore = matchStore,
        sourcePrefs = sourcePrefs,
        health = locator.getOrNull<SourceHealthStore>(),
        candidates = ::orderedCandidates,
        browseKind = {
            val mode = locator.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME
            browseKindFor(mode, ZModePrefs.streamKind)
        },
    )
    locator.registerSingleton(repo)

    locator.get<SourceMatcher>().bindSourceChanged(repo.playbackResolver::invalidateShow)

    locator.registerSingleton<CatalogueRepository>(
        CatalogueRouter(
            source = locator.get<SourceRepository>(),
            metadata = repo,
            enabled = { ZModePrefs.enabled },
            zmodeSourceId = ZmodeIds.SOURCE_ID,
        ),
    )

    locator.registerSingleton(repo.playbackResolver)
}

/** [ordered] narrowed to sources whose language is enabled ([allowedIds]). */
fun languageNarrowedCandidates(
    ordered: List<LoadedSource>,
    allowedIds: Set<String>,
): List<LoadedSource> {
    val narrowed = ordered.filter { allowedIds.contains(it.id) }
    return narrowed.ifEmpty { ordered }
}

/** Installed sources eligible for explicit picking or matching [kind]. */
fun candidatesForKind(
    repo: SourceRepository,
    kind: ZKind,
): List<LoadedSource> {
    val all = repo.pickableSources
    val mode = when (kind) {
        ZKind.MANGA -> ContentMode.MANGA
        ZKind.NOVEL -> ContentMode.NOVEL
        else -> ContentMode.ANIME
    }
    return all.filter { s ->
        if (isNuvioId(s.id)) {
            kind == ZKind.MOVIE || kind == ZKind.TV
        } else {
            sourceIdMatchesContentMode(s.id, mode)
        }
    }
}

/** Applies saved priority order and kind affinity partition for sweeps. */
fun sweepOrder(
    pool: List<LoadedSource>,
    kind: ZKind,
    savedOrder: List<String>,
): List<LoadedSource> = byKindAffinity(applySourceOrder(pool, savedOrder), kind)

/** Stable partition prioritizing sources that declare [kind]. */
fun byKindAffinity(
    pool: List<LoadedSource>,
    kind: ZKind,
): List<LoadedSource> {
    val declared: Set<String> = try {
        val (animeIds, movieIds) = ZModeUiHooks.categorizedSourceIds()
        val wantsVideoPool = kind == ZKind.MOVIE || kind == ZKind.TV
        if (wantsVideoPool) movieIds else animeIds
    } catch (_: Throwable) {
        return pool
    }
    if (declared.isEmpty()) return pool
    val matching = pool.filter { declared.contains(it.id) }
    val rest = pool.filter { !declared.contains(it.id) }
    return matching + rest
}

/** Shared by both [SourceMatcher] and [PlaybackResolver]. */
fun orderedCandidates(kind: ZKind): List<LoadedSource> {
    val prefs = sl.get<SourceOrderPrefs>()
    val repo = sl.get<SourceRepository>()
    return sweepOrder(
        pool = candidatesForKind(repo, kind).filter { !isNuvioId(it.id) },
        kind = kind,
        savedOrder = prefs.get(kind),
    )
}

/** Capped sweep list for Auto Resolve. */
fun sweepList(kind: ZKind): List<LoadedSource> =
    sweepCandidates(kind).take(sl.get<SourceOrderPrefs>().cap(kind))

/** Full un-capped ranked sweep list shown in Source Priority settings. */
fun sweepCandidates(kind: ZKind): List<LoadedSource> {
    val allowedIds = sl.get<SourceRepository>().loadedSources.mapTo(HashSet()) { it.id }
    val narrowed = languageNarrowedCandidates(orderedCandidates(kind), allowedIds)
    val ranked = rankByRecord(narrowed, ::sourceRecordOf)
    return applySourceOrder(ranked, sl.get<SourceOrderPrefs>().get(kind))
}

/** Runtime health/popularity metrics for [id]. */
fun sourceRecordOf(id: String): SourceRecord {
    val health = sl.get<SourceHealthStore>()
    val scores = sl.getOrNull<SourceScoreStore>()
    return SourceRecord(
        plays = scores?.plays(id) ?: 0,
        health = health.statusOf(id),
        responseMs = health.recordOf(id)?.responseMs,
    )
}

/** Pure helper mapping content mode + stream kind to browse [ZKind]. */
fun browseKindFor(mode: ContentMode, stream: StreamKind): ZKind = when (mode) {
    ContentMode.MANGA -> ZKind.MANGA
    ContentMode.NOVEL -> ZKind.NOVEL
    ContentMode.ANIME -> if (stream == StreamKind.MOVIE) ZKind.MOVIE else ZKind.ANIME
}
