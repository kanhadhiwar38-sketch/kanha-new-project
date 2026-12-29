/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/metadata_enrichment.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import com.example.core.models.CastMember
import com.example.core.models.MediaDetail
import com.example.core.models.MediaRelation
import com.example.core.models.PersonRef
import com.example.core.models.PersonSource
import com.example.core.models.ProviderType
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

/** Cast + Relations pair returned by [MetadataEnrichment.fetch]. */
data class EnrichmentExtras(
    val cast: List<CastMember> = emptyList(),
    val relations: List<MediaRelation> = emptyList(),
)

/** Bridge enum matching `AnimeProvider` until `metadata_provider_prefs.dart` is migrated. */
enum class EnrichmentAnimeProvider { ANILIST, MAL }

/** Bridge enum matching `VideoProvider` until `metadata_provider_prefs.dart` is migrated. */
enum class EnrichmentVideoProvider { TMDB, SIMKL }

/** Bridge snapshot matching `MetadataProviderPrefs`. */
data class EnrichmentProviderPrefs(
    val anime: EnrichmentAnimeProvider = EnrichmentAnimeProvider.ANILIST,
    val video: EnrichmentVideoProvider = EnrichmentVideoProvider.TMDB,
)

/**
 * One franchise season, mirroring Dart `SeasonEntry`
 * (`lib/core/zmode/season_chain.dart`): [number] is the real season number
 * (AniZip), [isCurrent] marks the title whose detail page is open.
 */
data class EnrichmentSeasonEntry(
    val malId: Int?,
    val title: String,
    val cover: String?,
    val episodes: Int?,
    val number: Int = 1,
    val anilistId: Int? = null,
    val isCurrent: Boolean = false,
)

/** Bridge DTO matching AniList media lookup result. */
data class EnrichmentAniListMedia(
    val id: Int,
    val episodes: Int?,
)

/**
 * Bridge contract matching `AniListApi` methods consumed by [MetadataEnrichment].
 * Wired when `lib/core/anilist/anilist_api.dart` is migrated.
 */
interface EnrichmentAniListGateway {
    suspend fun mediaByMalId(malId: Int): EnrichmentAniListMedia?
    suspend fun idMalByTitle(title: String): Int?
    suspend fun searchMedia(title: String): List<Map<String, Any?>>
    suspend fun readingExtras(malId: Int): EnrichmentExtras
    suspend fun readingExtrasBySearch(title: String): EnrichmentExtras
    suspend fun mediaExtras(malId: Int): EnrichmentExtras
    suspend fun mediaExtrasBySearch(title: String): EnrichmentExtras
    suspend fun animeStaff(malId: Int): Map<String, Any?>?
}

/** Bridge contract matching `SeasonChain.of(...)` until `season_chain.dart` is migrated. */
interface EnrichmentSeasonChainGateway {
    suspend fun of(
        anilistId: Int,
        currentTitle: String,
        currentMalId: Int,
        currentCover: String?,
        currentEpisodes: Int?,
    ): List<EnrichmentSeasonEntry>
}

/**
 * Fetches Cast + Relations for a title from a metadata API — AniList for anime
 * (keyed by MAL id), TMDB for movies/series (keyed by TMDB id). Works for ALL
 * sources because it keys off ids the providers already expose. Best-effort:
 * any miss/failure yields empty lists, so the Detail tabs fall back to their
 * empty state.
 */
class MetadataEnrichment(
    private val client: OkHttpClient,
    private val anilist: EnrichmentAniListGateway? = null,
    private val providerPrefs: (() -> EnrichmentProviderPrefs?)? = null,
    private val seasonChain: EnrichmentSeasonChainGateway? = null,
    private val simklIdResolver: (suspend (tmdbId: Int, isTv: Boolean) -> Int?)? = null,
    private val malClientIdProvider: () -> String? = { null },
    private val simklClientIdProvider: () -> String? = { null },
    moshi: Moshi = Moshi.Builder().build(),
) {
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
    )

    private val extrasLock = Any()
    private val extrasCache = LinkedHashMap<String, Deferred<EnrichmentExtras>>()

    private val badgesLock = Any()
    private val badgesCache = LinkedHashMap<String, Deferred<TitleBadges>>()

    private val seasonsLock = Any()
    private val seasonsCache = LinkedHashMap<Int, Deferred<List<EnrichmentSeasonEntry>>>()

    /**
     * Drop the cached extras/seasons/badges for [d] so the next lookup
     * really refetches. The detail page calls this on an explicit refresh
     * (and on its one quiet extras retry); ordinary re-opens reuse the
     * session cache, empty results included — see [fetch].
     */
    fun invalidate(d: MediaDetail) {
        synchronized(extrasLock) { extrasCache.remove(extrasKey(d)) }
        synchronized(badgesLock) { badgesCache.remove(badgesKey(d)) }
        d.malId?.let { malId -> synchronized(seasonsLock) { seasonsCache.remove(malId) } }
    }

    private fun extrasKey(d: MediaDetail): String =
        "${d.type.wireValue}|${d.malId}|${d.tmdbId}|${d.tmdbIsTv}|${d.title.lowercase()}"

    private fun badgesKey(d: MediaDetail): String =
        "${d.tmdbId}|${d.imdbId}|${d.tmdbIsTv}|${d.malId}|${d.type.wireValue}"

    /**
     * The franchise's seasons in order, or empty when [d] has no prequel and no
     * sequel — the ordinary case. Anime only.
     *
     * Cached per MAL id for the session (empty included): the walk is a
     * request per hop plus the `mediaByMalId` resolve, and re-running it on
     * every detail open / extras cycle was pure churn. [invalidate] (pull
     * refresh) is the way back to the network.
     */
    suspend fun seasons(d: MediaDetail): List<EnrichmentSeasonEntry> {
        if (d.type != ProviderType.ANIME) return emptyList()
        val malId = d.malId ?: return emptyList()
        val deferred: Deferred<List<EnrichmentSeasonEntry>>
        val isOwner: Boolean
        synchronized(seasonsLock) {
            val hit = seasonsCache.remove(malId)
            if (hit != null) {
                seasonsCache[malId] = hit // most recently used goes last
                deferred = hit
                isOwner = false
            } else {
                val ours = CompletableDeferred<List<EnrichmentSeasonEntry>>()
                seasonsCache[malId] = ours
                if (seasonsCache.size > SEASONS_CACHE_MAX) {
                    val firstKey = seasonsCache.entries.first().key
                    seasonsCache.remove(firstKey)
                }
                deferred = ours
                isOwner = true
            }
        }
        if (!isOwner) return deferred.await()

        val ours = deferred as CompletableDeferred<List<EnrichmentSeasonEntry>>
        return try {
            val result = seasonsUncached(d, malId)
            ours.complete(result)
            result
        } catch (ce: CancellationException) {
            synchronized(seasonsLock) { seasonsCache.remove(malId, ours) }
            ours.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            synchronized(seasonsLock) { seasonsCache.remove(malId, ours) }
            ours.complete(emptyList())
            emptyList()
        }
    }

    private suspend fun seasonsUncached(
        d: MediaDetail,
        malId: Int,
    ): List<EnrichmentSeasonEntry> {
        val api = anilist ?: return emptyList()
        val chain = seasonChain ?: return emptyList()
        return try {
            val media = api.mediaByMalId(malId) ?: return emptyList()
            chain.of(
                anilistId = media.id,
                currentTitle = d.title,
                currentMalId = malId,
                currentCover = d.cover,
                currentEpisodes = media.episodes,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Resolve a MAL id for an id-less ANIME from its title (AniList search).
     * Best-effort, null on miss / non-anime.
     */
    suspend fun resolveMalId(d: MediaDetail): Int? {
        if (d.malId != null) return d.malId
        if (d.type != ProviderType.ANIME || d.title.trim().isEmpty()) return null
        val api = anilist ?: return null
        return try {
            api.idMalByTitle(d.title)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * A movie-typed title from an anime-capable source may actually be anime
     * the plugin mislabeled. Return its MAL id ONLY on a strict AniList match
     * (exact normalized title + year within ±1); a known year is required.
     */
    suspend fun promoteMovieToAnimeMalId(d: MediaDetail): Int? {
        val year = d.year?.trim()?.toIntOrNull() ?: return null
        if (d.title.trim().isEmpty()) return null
        val api = anilist ?: return null
        return try {
            val candidates = api.searchMedia(d.title)
            confidentAnimeMalId(d.title, year, candidates)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Cast + Relations for [d].
     *
     * Cast always comes from AniList or TMDB. Relations follow the user's
     * provider where that provider supports them — see [providerRelations].
     */
    suspend fun fetch(d: MediaDetail): EnrichmentExtras {
        val key = extrasKey(d)
        val deferred: Deferred<EnrichmentExtras>
        val isOwner: Boolean
        synchronized(extrasLock) {
            val hit = extrasCache.remove(key)
            if (hit != null) {
                extrasCache[key] = hit // most recently used goes last
                deferred = hit
                isOwner = false
            } else {
                val ours = CompletableDeferred<EnrichmentExtras>()
                extrasCache[key] = ours
                if (extrasCache.size > EXTRAS_CACHE_MAX) {
                    val firstKey = extrasCache.entries.first().key
                    extrasCache.remove(firstKey)
                }
                deferred = ours
                isOwner = true
            }
        }
        if (!isOwner) return deferred.await()

        val ours = deferred as CompletableDeferred<EnrichmentExtras>
        return try {
            // An empty result is cached as "attempted" for the session:
            // evicting it (the old behaviour) made every later enrich
            // cycle refetch the same miss — three fetches per detail open
            // once the Overview's retry item joined in, each toggling the
            // page's loading state. A thrown failure still evicts below,
            // and [invalidate] (refresh / the one quiet retry) reopens
            // the network path deliberately.
            val result = fetchUncached(d)
            ours.complete(result)
            result
        } catch (ce: CancellationException) {
            synchronized(extrasLock) { extrasCache.remove(key, ours) }
            ours.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            synchronized(extrasLock) { extrasCache.remove(key, ours) }
            ours.complete(EnrichmentExtras())
            EnrichmentExtras()
        }
    }

    private suspend fun fetchUncached(d: MediaDetail): EnrichmentExtras = coroutineScope {
        val baseDeferred = async { baseExtras(d) }
        val ownDeferred = async { providerRelations(d) }
        val base = baseDeferred.await()
        val own = ownDeferred.await()
        if (own.isNullOrEmpty()) base else base.copy(relations = own)
    }

    private suspend fun baseExtras(d: MediaDetail): EnrichmentExtras {
        return try {
            // Reading kinds are decided FIRST, before any id branch.
            if (d.type == ProviderType.MANGA || d.type == ProviderType.NOVEL) {
                val api = anilist ?: return EnrichmentExtras()
                if (d.malId != null) {
                    val byId = api.readingExtras(d.malId)
                    if (byId.cast.isNotEmpty() || byId.relations.isNotEmpty()) return byId
                }
                if (d.title.trim().isNotEmpty()) {
                    return api.readingExtrasBySearch(d.title)
                }
                return EnrichmentExtras()
            }
            if (d.malId != null && anilist != null) return anilist.mediaExtras(d.malId)
            if (d.tmdbId != null) return fetchTmdb(d.tmdbId, d.tmdbIsTv)
            if (d.type == ProviderType.ANIME && d.title.trim().isNotEmpty() && anilist != null) {
                return anilist.mediaExtrasBySearch(d.title)
            }
            EnrichmentExtras()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            EnrichmentExtras()
        }
    }

    private suspend fun providerRelations(d: MediaDetail): List<MediaRelation>? {
        val prefs = providerPrefs?.invoke() ?: return null
        return try {
            val reading = d.type == ProviderType.MANGA || d.type == ProviderType.NOVEL
            if (reading || d.type == ProviderType.ANIME) {
                if (prefs.anime != EnrichmentAnimeProvider.MAL || d.malId == null) return null
                return malRelations(d.malId, reading = reading)
            }
            if (prefs.video != EnrichmentVideoProvider.SIMKL || d.tmdbId == null) return null
            simklRelations(d.tmdbId, isTv = d.tmdbIsTv)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun malRelations(id: Int, reading: Boolean): List<MediaRelation> {
        val clientId = malClientIdProvider()?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val kind = if (reading) "manga" else "anime"
        val relKey = if (reading) "related_manga" else "related_anime"
        val data = get(
            url = "https://api.myanimelist.net/v2/$kind/$id",
            query = mapOf("fields" to "$relKey,recommendations"),
            headers = mapOf("X-MAL-CLIENT-ID" to clientId),
        ) ?: return emptyList()
        val out = ArrayList<MediaRelation>()
        fun take(key: String, fallbackLabel: String?) {
            val list = data[key] as? List<*> ?: return
            for (entry in list.take(20)) {
                val e = entry as? Map<*, *> ?: continue
                val node = e["node"] as? Map<*, *> ?: continue
                val title = (node["title"] as? String)?.trim().orEmpty()
                if (title.isEmpty()) continue
                val pic = node["main_picture"] as? Map<*, *>
                out.add(
                    MediaRelation(
                        title = title,
                        cover = (pic?.get("large") ?: pic?.get("medium")) as? String,
                        relation = (e["relation_type_formatted"] as? String) ?: fallbackLabel,
                        malId = if (reading) null else (node["id"] as? Number)?.toInt(),
                    ),
                )
            }
        }
        take(relKey, null)
        take("recommendations", "Recommended")
        return out
    }

    private suspend fun simklRelations(tmdbId: Int, isTv: Boolean): List<MediaRelation> {
        val clientId = simklClientIdProvider()?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val resolver = simklIdResolver ?: return emptyList()
        val simklId = resolver(tmdbId, isTv) ?: return emptyList()
        val full = get(
            url = "https://api.simkl.com/${if (isTv) "tv" else "movies"}/$simklId",
            query = mapOf("extended" to "full"),
            headers = mapOf("simkl-api-key" to clientId),
        ) ?: return emptyList()
        val out = ArrayList<MediaRelation>()
        for (key in listOf("relations", "users_recommendations")) {
            val entries = full[key] as? List<*> ?: continue
            for (entry in entries.take(20)) {
                val e = entry as? Map<*, *> ?: continue
                val title = ((e["en_title"] ?: e["title"]) as? String)?.trim().orEmpty()
                if (title.isEmpty()) continue
                val poster = e["poster"] as? String
                out.add(
                    MediaRelation(
                        title = title,
                        cover = if (!poster.isNullOrEmpty()) "https://simkl.in/posters/${poster}_m.jpg" else null,
                        relation = (e["relation_type"] as? String) ?: "Recommended",
                    ),
                )
            }
        }
        return out
    }

    private suspend fun fetchTmdb(id: Int, isTv: Boolean): EnrichmentExtras = coroutineScope {
        val kind = if (isTv) "tv" else "movie"
        // Safe as a pair ONLY because [get] answers null on failure instead of throwing.
        val creditsDeferred = async { get("$TMDB_BASE/$kind/$id/credits") }
        val recsDeferred = async { get("$TMDB_BASE/$kind/$id/recommendations") }
        val credits = creditsDeferred.await()
        val recs = recsDeferred.await()

        val cast = ArrayList<CastMember>()
        val castList = credits?.get("cast") as? List<*>
        if (castList != null) {
            for (entry in castList.take(24)) {
                val c = entry as? Map<*, *> ?: continue
                val name = c["name"] as? String ?: continue
                if (name.isEmpty()) continue
                val pp = c["profile_path"] as? String
                val personId = (c["id"] as? Number)?.toInt()
                val photo = if (!pp.isNullOrEmpty()) "$TMDB_IMG/w185$pp" else null
                cast.add(
                    CastMember(
                        name = name,
                        role = c["character"] as? String,
                        photo = photo,
                        person = if (personId == null) {
                            null
                        } else {
                            PersonRef(
                                id = personId,
                                source = PersonSource.TMDB,
                                name = name,
                                photo = photo,
                            )
                        },
                    ),
                )
            }
        }

        val relations = ArrayList<MediaRelation>()
        val results = recs?.get("results") as? List<*>
        if (results != null) {
            for (entry in results.take(20)) {
                val r = entry as? Map<*, *> ?: continue
                val title = (r["title"] ?: r["name"]) as? String ?: continue
                if (title.isEmpty()) continue
                val poster = r["poster_path"] as? String
                relations.add(
                    MediaRelation(
                        title = title,
                        cover = if (!poster.isNullOrEmpty()) "$TMDB_IMG/w342$poster" else null,
                        relation = "Recommended",
                        tmdbId = (r["id"] as? Number)?.toInt(),
                        tmdbIsTv = isTv,
                    ),
                )
            }
        }
        EnrichmentExtras(cast = cast, relations = relations)
    }

    /**
     * Resolves a TMDB id for a title that exposes none by searching TMDB by
     * [title] (+ [year] when known). Conservative: prefers a year-constrained,
     * exact-title match; returns null when nothing reasonable is found.
     */
    suspend fun resolveTmdbId(title: String, year: String?, isTv: Boolean): Int? {
        val q = normSpaced(title)
        if (q.isEmpty()) return null
        val kind = if (isTv) "tv" else "movie"
        val yr = year?.trim()?.toIntOrNull()
        val passes = buildList {
            if (yr != null) add(true)
            add(false)
        }
        for (useYear in passes) {
            val params = LinkedHashMap<String, String>()
            params["query"] = title.trim()
            if (useYear && yr != null) {
                params[if (isTv) "first_air_date_year" else "year"] = yr.toString()
            }
            val res = get("$TMDB_BASE/search/$kind", params)
            val results = res?.get("results") as? List<*> ?: continue
            if (results.isEmpty()) continue
            var best: Map<*, *>? = null
            for (entry in results) {
                val r = entry as? Map<*, *> ?: continue
                val name = ((r["title"] ?: r["name"]) as? String).orEmpty()
                if (normSpaced(name) == q) {
                    best = r
                    break
                }
            }
            best = best ?: (results.firstOrNull() as? Map<*, *>)
            val id = (best?.get("id") as? Number)?.toInt()
            if (id != null) return id
        }
        return null
    }

    /**
     * The age tag, IMDb score, and key credits for [d], cached for the session.
     */
    suspend fun badges(d: MediaDetail): TitleBadges {
        val key = badgesKey(d)
        val deferred: Deferred<TitleBadges>
        val isOwner: Boolean
        synchronized(badgesLock) {
            val hit = badgesCache.remove(key)
            if (hit != null) {
                badgesCache[key] = hit
                deferred = hit
                isOwner = false
            } else {
                val ours = CompletableDeferred<TitleBadges>()
                badgesCache[key] = ours
                if (badgesCache.size > BADGES_CACHE_MAX) {
                    val firstKey = badgesCache.entries.first().key
                    badgesCache.remove(firstKey)
                }
                deferred = ours
                isOwner = true
            }
        }
        if (!isOwner) return deferred.await()

        val ours = deferred as CompletableDeferred<TitleBadges>
        return try {
            val result = badgesUncached(d)
            if (result.isEmpty) {
                synchronized(badgesLock) { badgesCache.remove(key, ours) }
            }
            ours.complete(result)
            result
        } catch (ce: CancellationException) {
            synchronized(badgesLock) { badgesCache.remove(key, ours) }
            ours.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            synchronized(badgesLock) { badgesCache.remove(key, ours) }
            ours.complete(TitleBadges())
            TitleBadges()
        }
    }

    private suspend fun badgesUncached(d: MediaDetail): TitleBadges = coroutineScope {
        var isTv = d.tmdbIsTv
        var tmdbId = d.tmdbId
        var age: String? = null
        var directors: List<String> = emptyList()
        var writers: List<String> = emptyList()
        var creators: List<String> = emptyList()
        var imdbId = d.imdbId?.takeIf { it.startsWith("tt") }

        val staffDeferred = if (d.type == ProviderType.ANIME && d.malId != null && anilist != null) {
            async {
                runCatching { anilistStaffCredits(anilist.animeStaff(d.malId)) }.getOrNull()
            }
        } else {
            null
        }

        if (tmdbId == null && imdbId != null) {
            val found = tmdbFromFind(
                get("$TMDB_BASE/find/$imdbId", mapOf("external_source" to "imdb_id")),
            )
            if (found != null) {
                tmdbId = found.id
                isTv = found.isTv
            }
        }

        var tmdbDirectors: List<String> = emptyList()
        var tmdbWriters: List<String> = emptyList()
        if (tmdbId != null) {
            val kind = if (isTv) "tv" else "movie"
            val tmdb = get(
                "$TMDB_BASE/$kind/$tmdbId",
                mapOf(
                    "append_to_response" to if (isTv) {
                        "content_ratings,external_ids"
                    } else {
                        "release_dates,external_ids,credits"
                    },
                ),
            )
            if (tmdb != null) {
                age = certificationFrom(tmdb, isTv = isTv)
                imdbId = imdbId ?: imdbIdFrom(tmdb)
                if (isTv) {
                    creators = tmdbCreators(tmdb)
                } else {
                    val crew = tmdbCrewCredits(tmdb)
                    tmdbDirectors = crew.directors
                    tmdbWriters = crew.writers
                }
            }
        }

        var imdb: String? = null
        if (imdbId != null) {
            val meta = get(
                "https://v3-cinemeta.strem.io/meta/${if (isTv) "series" else "movie"}/$imdbId.json",
            )
            imdb = imdbRatingFrom(meta)
            val c = cinemetaCredits(meta)
            directors = c.directors
            writers = c.writers
        }

        // Cinemeta first, then TMDB's crew, then (anime) AniList's staff.
        if (directors.isEmpty()) directors = tmdbDirectors
        if (writers.isEmpty()) writers = tmdbWriters
        if (staffDeferred != null && (directors.isEmpty() || writers.isEmpty())) {
            val staff = staffDeferred.await()
            if (staff != null) {
                if (directors.isEmpty()) directors = staff.directors
                if (writers.isEmpty()) writers = staff.writers
            }
        }

        TitleBadges(
            ageRating = age,
            imdbRating = imdb,
            directors = directors,
            writers = writers,
            creators = creators,
        )
    }

    // Must never throw — parallel callers in fetchTmdb depend on null-on-error.
    private suspend fun get(
        url: String,
        query: Map<String, String>? = null,
        headers: Map<String, String>? = null,
    ): Map<String, Any?>? = withContext(Dispatchers.IO) {
        val httpUrl = url.toHttpUrlOrNull()?.let { base ->
            if (query.isNullOrEmpty()) {
                base
            } else {
                base.newBuilder().apply {
                    for ((k, v) in query) addQueryParameter(k, v)
                }.build()
            }
        } ?: return@withContext null

        val request = Request.Builder()
            .url(httpUrl)
            .apply {
                headers?.forEach { (k, v) -> header(k, v) }
            }
            .get()
            .build()
        try {
            client.newCall(request).execute().use { res ->
                // Error bodies (401/404 JSON) are not payloads; every
                // caller already treats null as "no enrichment".
                if (!res.isSuccessful) return@withContext null
                val body = res.body?.string() ?: return@withContext null
                mapAdapter.fromJson(body)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val TMDB_BASE = "https://api.themoviedb.org/3"
        private const val TMDB_IMG = "https://image.tmdb.org/t/p"
        private const val EXTRAS_CACHE_MAX = 40
        private const val BADGES_CACHE_MAX = 60
        private const val SEASONS_CACHE_MAX = 40

        private val SEASON_SUFFIX_REGEX = Regex(
            "^(season\\d*|\\d+(nd|rd|th|st)?season|\\d+|ii|iii|iv|v|vi|part\\d*|cour\\d*|final(season)?)$",
        )
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]")
        private val NON_ALNUM_RUN_REGEX = Regex("[^a-z0-9]+")

        /**
         * Pure guard: the MAL id of the first AniList candidate whose normalized
         * title (romaji OR english) matches [title] (exact or season-suffixed)
         * and whose `seasonYear` is within ±1 of [year]. Null if none.
         */
        fun confidentAnimeMalId(
            title: String,
            year: Int,
            candidates: List<Map<String, Any?>>,
        ): Int? {
            val q = normTitle(title)
            if (q.isEmpty()) return null
            for (m in candidates) {
                val sy = (m["seasonYear"] as? Number)?.toInt() ?: continue
                if (abs(sy - year) > 1) continue
                val t = m["title"] as? Map<*, *>
                val romaji = if (t != null) normTitle((t["romaji"] ?: "").toString()) else ""
                val english = if (t != null) normTitle((t["english"] ?: "").toString()) else ""
                if (titleMatches(q, romaji) || titleMatches(q, english)) {
                    val idMal = (m["idMal"] as? Number)?.toInt()
                    if (idMal != null) return idMal
                }
            }
            return null
        }

        private fun titleMatches(q: String, cand: String): Boolean {
            if (cand.isEmpty()) return false
            if (q == cand) return true
            if (cand.startsWith(q)) {
                return SEASON_SUFFIX_REGEX.matches(cand.substring(q.length))
            }
            return false
        }

        private fun normTitle(s: String): String =
            s.lowercase().replace(NON_ALNUM_REGEX, "")

        private fun normSpaced(s: String): String =
            s.lowercase().replace(NON_ALNUM_RUN_REGEX, " ").trim()
    }
}
