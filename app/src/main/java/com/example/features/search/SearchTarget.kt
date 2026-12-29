/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/search_target.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import com.example.core.di.sl
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.mode.sourceIdMatchesContentMode
import com.example.core.repository.SourceRepository
import com.example.core.stremio.K_STREMIO_SOURCE_ID
import com.example.core.stremio.StremioManager
import com.example.core.zmode.MetadataRepository
import com.example.core.zmode.PreferredProvider
import java.util.Locale

/**
 * What one TV search runs on: a metadata provider, every source, or one
 * source (Stremio included, as source id `stremio`).
 *
 * Picked from the TV search page's target chip or the phone remote, for that
 * search page only: the saved metadata provider and Home's catalogue stay as
 * they are.
 */
class SearchTarget private constructor(
    /** Set for a metadata target. */
    val provider: PreferredProvider?,
    /** Set for a single-source target. */
    val sourceId: String?,
) {
    /** Metadata search on [provider] (AniList, MyAnimeList, TMDB or Simkl). */
    constructor(provider: PreferredProvider) : this(provider, null)

    private constructor(sourceId: String?) : this(null, sourceId)

    /** True for a metadata provider target. */
    val isMetadata: Boolean
        get() = provider != null

    /**
     * Stable id used on the wire to the phone remote: `meta:<provider>`,
     * `all`, or the source id. Provider names use the Dart enum spelling
     * (`anilist`, `mal`, `tmdb`, `simkl`) so the wire form is unchanged.
     */
    val id: String
        get() = provider?.let { "meta:${it.name.lowercase(Locale.ROOT)}" }
            ?: sourceId
            ?: "all"

    override fun equals(other: Any?): Boolean =
        other is SearchTarget &&
            other.provider == provider &&
            other.sourceId == sourceId

    override fun hashCode(): Int = 31 * (provider?.hashCode() ?: 0) + (sourceId?.hashCode() ?: 0)

    override fun toString(): String = "SearchTarget($id)"

    companion object {
        /** Search across every source for the mode. */
        fun allSources(): SearchTarget = SearchTarget(null as String?)

        /** Search on the single source [sourceId] (`stremio` for Stremio). */
        fun source(sourceId: String): SearchTarget = SearchTarget(sourceId)

        /** The target for [id] as produced by [SearchTarget.id], or null when unknown. */
        fun fromId(id: String): SearchTarget? {
            if (id == "all") return allSources()
            if (id.startsWith("meta:")) {
                val name = id.substring(5)
                for (p in PreferredProvider.entries) {
                    if (p.name.lowercase(Locale.ROOT) == name) return SearchTarget(p)
                }
                return null
            }
            return if (id.isEmpty()) null else source(id)
        }
    }
}

/** Display name of metadata provider [p]. */
fun searchProviderName(p: PreferredProvider): String = when (p) {
    PreferredProvider.ANILIST -> "AniList"
    PreferredProvider.MAL -> "MyAnimeList"
    PreferredProvider.TMDB -> "TMDB"
    PreferredProvider.SIMKL -> "Simkl"
}

/** Display name of [target] on this device. */
fun searchTargetName(target: SearchTarget, allSources: String): String {
    val provider = target.provider
    if (provider != null) return searchProviderName(provider)
    val id = target.sourceId ?: return allSources
    if (id == K_STREMIO_SOURCE_ID) return "Stremio"
    return if (sl.isRegistered<SourceRepository>()) {
        sl<SourceRepository>().displayName(id)
    } else {
        id
    }
}

/**
 * Every target the TV search can switch to, in display order: the metadata
 * providers for the current browse kind (saved one first), Stremio when an
 * addon is enabled, all sources, then each installed source for the mode.
 *
 * [everyKind] lists the anime and the movie catalogues whatever Home shows
 * (the TV Sources page), Home's own first. [includeAllSources] adds the
 * all-sources entry. [mode] overrides the Home content mode, like the
 * search's own forced mode.
 */
fun tvSearchTargets(
    includeAllSources: Boolean = false,
    everyKind: Boolean = false,
    mode: ContentMode? = null,
): List<SearchTarget> {
    val providers = ArrayList<PreferredProvider>()
    if (sl.isRegistered<MetadataRepository>()) {
        try {
            val repo = sl<MetadataRepository>()
            providers.addAll(
                if (everyKind) repo.allSearchProviders() else repo.searchProviders(),
            )
        } catch (_: Throwable) {
            // A catalogue that cannot say (test fakes) offers no providers.
        }
    }
    val stremio = sl.isRegistered<StremioManager>() &&
        sl<StremioManager>().enabled.isNotEmpty()
    val contentMode = mode
        ?: if (sl.isRegistered<ContentModeCubit>()) {
            sl<ContentModeCubit>().state
        } else {
            null
        }
    val sources = if (sl.isRegistered<SourceRepository>()) {
        sl<SourceRepository>().loadedSources
    } else {
        emptyList()
    }
    return buildList {
        for (p in providers) add(SearchTarget(p))
        if (stremio) add(SearchTarget.source(K_STREMIO_SOURCE_ID))
        if (includeAllSources) add(SearchTarget.allSources())
        for (s in sources) {
            if (s.id != K_STREMIO_SOURCE_ID &&
                (contentMode == null || sourceIdMatchesContentMode(s.id, contentMode))
            ) {
                add(SearchTarget.source(s.id))
            }
        }
    }
}

/**
 * Id of a catalogue provider's result group in a TV all-sources search;
 * the same as its [SearchTarget] metadata id, so the Sources page and the
 * result rows agree.
 */
fun catalogueGroupId(p: PreferredProvider): String =
    "meta:${p.name.lowercase(Locale.ROOT)}"

/**
 * The catalogue provider a result group id from [catalogueGroupId] names,
 * or null for a source's group.
 */
fun catalogueOfGroupId(id: String): PreferredProvider? =
    SearchTarget.fromId(id)?.provider
