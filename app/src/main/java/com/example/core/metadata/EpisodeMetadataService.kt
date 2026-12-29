/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/episode_metadata_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import com.example.core.hive.openBoxSafely
import com.example.core.models.Episode
import com.example.core.models.ProviderType
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * One episode's fetched extras. Any field may be null (source lacked it).
 */
data class EpisodeMeta(
    val title: String? = null,
    val overview: String? = null,
    val image: String? = null,
    val rating: Double? = null,
    val runtime: Int? = null,
    val airDate: String? = null,
)

/**
 * Per-episode title / synopsis / still / rating / runtime for the episode list.
 *
 * Best-effort: every method returns an empty map on any error/timeout and never
 * throws. Anime uses AniZip (by MAL id) for titles/synopses, then backfills
 * missing stills from TMDB via AniZip's `themoviedb_id` mapping. Movie-source
 * TV series use one TMDB season call. Results are cached in memory for the
 * session AND on disk ([openBoxSafely]) so a re-opened title fills in instantly.
 */
class EpisodeMetadataService(
    baseClient: OkHttpClient,
    moshi: Moshi = Moshi.Builder().build(),
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .connectTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private val anyMapAdapter = moshi.adapter<Any>(Any::class.java)
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val jsonMapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    private val animeCache = ConcurrentHashMap<Int, Map<Int, EpisodeMeta>>()
    private val tvCache = ConcurrentHashMap<String, Map<Int, EpisodeMeta>>()

    /** malId -> season number, 0 meaning "AniZip has no mapping". */
    private val seasonCache = ConcurrentHashMap<Int, Int>()

    // In-flight requests, so a prefetch (fired at tap time) and the later
    // enrichment call share ONE request instead of hitting the network twice.
    private val animeInflight = ConcurrentHashMap<Int, Deferred<Map<Int, EpisodeMeta>>>()
    private val tvInflight = ConcurrentHashMap<String, Deferred<Map<Int, EpisodeMeta>>>()

    /**
     * Fetch (or prefetch) anime episode metadata by MAL id. Cached in memory +
     * on disk; concurrent callers share the in-flight request. Best-effort —
     * never throws.
     */
    suspend fun animeEpisodeMeta(malId: Int): Map<Int, EpisodeMeta> {
        animeCache[malId]?.let { return it }
        val ours = CompletableDeferred<Map<Int, EpisodeMeta>>()
        val existing = animeInflight.putIfAbsent(malId, ours)
        if (existing != null) return existing.await()
        return try {
            val result = fetchAnime(malId)
            ours.complete(result)
            result
        } catch (ce: CancellationException) {
            ours.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            ours.complete(emptyMap())
            emptyMap()
        } finally {
            animeInflight.remove(malId, ours)
        }
    }

    private suspend fun fetchAnime(malId: Int): Map<Int, EpisodeMeta> {
        val disk = readDisk("a:$malId")
        if (disk != null) {
            val parsed = parseAniZip(disk)
            val filled = backfillStillsFromTmdb(parsed, parseAniZipTmdbId(disk))
            animeCache[malId] = filled
            return filled
        }
        return try {
            val raw = getJsonString("https://api.ani.zip/mappings?mal_id=$malId") ?: return emptyMap()
            val data = decodeJson(raw)
            val out = parseAniZip(data)
            if (out.isNotEmpty()) writeDiskRaw("a:$malId", raw)
            val filled = backfillStillsFromTmdb(out, parseAniZipTmdbId(data))
            animeCache[malId] = filled
            filled
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    /**
     * The real season number for [malId], or null when AniZip has no mapping.
     *
     * Shares the episode payload's disk cache, so on a title whose episode list
     * has already been enriched this costs nothing at all.
     */
    suspend fun animeSeasonNumber(malId: Int): Int? {
        seasonCache[malId]?.let { return if (it == 0) null else it }
        val disk = readDisk("a:$malId")
        if (disk != null) {
            val n = parseAniZipSeason(disk)
            seasonCache[malId] = n ?: 0
            return n
        }
        return try {
            val raw = getJsonString("https://api.ani.zip/mappings?mal_id=$malId") ?: return null
            val data = decodeJson(raw)
            val n = parseAniZipSeason(data)
            if (parseAniZip(data).isNotEmpty()) {
                writeDiskRaw("a:$malId", raw)
            }
            // 0 stands for "asked, and there is no answer" — without it an unmapped
            // title is re-requested on every open.
            seasonCache[malId] = n ?: 0
            n
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * AniZip only attaches stills to early episodes on long shows (Shippuden:
     * 1–32). Later range chips then fall back to the show poster. AniZip's
     * `mappings.themoviedb_id` points at the same title on TMDB, which has
     * per-episode stills across every season — fill the gaps from there.
     */
    private suspend fun backfillStillsFromTmdb(
        base: Map<Int, EpisodeMeta>,
        tmdbId: Int?,
    ): Map<Int, EpisodeMeta> {
        if (tmdbId == null || base.isEmpty()) return base
        if (base.values.all { !it.image.isNullOrEmpty() }) return base
        return try {
            val raw = getJsonString("$TMDB_BASE/tv/$tmdbId") ?: return base
            val data = decodeJson(raw) as? Map<*, *> ?: return base
            val seasons = data["seasons"] as? List<*> ?: return base
            if (seasons.isEmpty()) return base
            val seasonInfos = seasons.mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                val number = (map["season_number"] as? Number)?.toInt() ?: 0
                val count = (map["episode_count"] as? Number)?.toInt() ?: 0
                if (number >= 1 && count > 0) number to count else null
            }
            if (seasonInfos.isEmpty()) return base

            // Parallel season fetches — each is disk/memory cached by [tvEpisodeMeta].
            val seasonMaps = coroutineScope {
                seasonInfos.map { (number, _) ->
                    async { tvEpisodeMeta(tmdbId, number) }
                }.awaitAll()
            }

            val out = LinkedHashMap(base)
            var absoluteBase = 0
            for (i in seasonInfos.indices) {
                val (_, count) = seasonInfos[i]
                val seasonMeta = seasonMaps[i]
                if (seasonMeta.isNotEmpty()) {
                    val nums = seasonMeta.keys.sorted()
                    val minNum = nums.first()
                    val maxNum = nums.last()
                    for ((epNum, meta) in seasonMeta) {
                        val abs = absoluteEpisodeNumber(
                            seasonEpisodeNumber = epNum,
                            seasonEpisodeCount = count,
                            absoluteBase = absoluteBase,
                            minNumInSeason = minNum,
                            maxNumInSeason = maxNum,
                        )
                        val still = meta.image
                        if (still.isNullOrEmpty()) continue
                        val existing = out[abs]
                        if (existing == null) {
                            out[abs] = EpisodeMeta(
                                title = meta.title,
                                overview = meta.overview,
                                image = still,
                                rating = meta.rating,
                                runtime = meta.runtime,
                                airDate = meta.airDate,
                            )
                        } else if (existing.image.isNullOrEmpty()) {
                            out[abs] = existing.copy(image = still)
                        }
                    }
                }
                absoluteBase += count
            }
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            base
        }
    }

    suspend fun tvEpisodeMeta(tmdbId: Int, season: Int): Map<Int, EpisodeMeta> {
        val key = "$tmdbId:$season"
        tvCache[key]?.let { return it }
        val ours = CompletableDeferred<Map<Int, EpisodeMeta>>()
        val existing = tvInflight.putIfAbsent(key, ours)
        if (existing != null) return existing.await()
        return try {
            val result = fetchTv(tmdbId, season, key)
            ours.complete(result)
            result
        } catch (ce: CancellationException) {
            ours.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            ours.complete(emptyMap())
            emptyMap()
        } finally {
            tvInflight.remove(key, ours)
        }
    }

    private suspend fun fetchTv(
        tmdbId: Int,
        season: Int,
        key: String,
    ): Map<Int, EpisodeMeta> {
        val disk = readDisk("t:$key")
        if (disk != null) {
            return parseTmdbSeason(disk).also { tvCache[key] = it }
        }
        return try {
            val raw = getJsonString("$TMDB_BASE/tv/$tmdbId/season/$season") ?: return emptyMap()
            val out = parseTmdbSeason(decodeJson(raw))
            if (out.isNotEmpty()) writeDiskRaw("t:$key", raw)
            tvCache[key] = out
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    /**
     * Return [episodes] with title / synopsis / still / rating / runtime filled
     * in, best-effort. Anime (mal id) matches by absolute episode number in one
     * AniZip call; a movie-source TV series (tmdb id + isTv) fetches each season
     * and matches by number within it. Any miss returns the episodes unchanged.
     */
    suspend fun enrich(
        episodes: List<Episode>,
        type: ProviderType,
        malId: Int? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
    ): List<Episode> {
        if (episodes.isEmpty()) return episodes
        if (type == ProviderType.ANIME && malId != null) {
            val meta = animeEpisodeMeta(malId)
            return mergeMeta(episodes) { e -> meta[intNumber(e)] }
        }
        if (tmdbId != null && tmdbIsTv) {
            val seasons = episodes.mapTo(LinkedHashSet()) { it.season ?: 1 }
            val bySeason = HashMap<Int, Map<Int, EpisodeMeta>>(seasons.size)
            for (s in seasons) {
                bySeason[s] = tvEpisodeMeta(tmdbId, s)
            }
            if (bySeason.values.all { it.isEmpty() }) return episodes
            return mergeMeta(episodes) { e -> bySeason[e.season ?: 1]?.get(intNumber(e)) }
        }
        return episodes
    }

    // ── HTTP & Disk cache (best-effort; a miss/failure just falls through) ────

    private suspend fun getJsonString(url: String): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().build()
        try {
            client.newCall(req).execute().use { res ->
                if (res.code >= 500) return@withContext null
                res.body?.string()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeJson(raw: String): Any? = try {
        anyMapAdapter.fromJson(raw)
    } catch (_: Throwable) {
        null
    }

    private suspend fun readDisk(key: String): Any? = try {
        val box = openBoxSafely(BOX_NAME)
        val raw = box.getString(key) ?: return null
        decodeJson(raw)
    } catch (_: Throwable) {
        null
    }

    private suspend fun writeDiskRaw(key: String, rawJson: String) {
        try {
            val box = openBoxSafely(BOX_NAME)
            box.put(key, rawJson)
        } catch (_: Throwable) {
            // cache is optional
        }
    }

    @Suppress("unused")
    private suspend fun writeDisk(key: String, data: Map<String, Any?>) {
        try {
            writeDiskRaw(key, jsonMapAdapter.toJson(data))
        } catch (_: Throwable) {
            // cache is optional
        }
    }

    companion object {
        const val BOX_NAME = "episode_meta"
        private const val TMDB_BASE = "https://api.themoviedb.org/3"
        private const val TMDB_IMG = "https://image.tmdb.org/t/p/w300"
        private const val REQUEST_TIMEOUT_SECONDS = 6L

        /**
         * AniZip: `{ episodes: { "1": { title{en}, overview|summary, image, rating,
         * runtime|length, airDate }, ... } }`. Reads both `overview` and `summary`
         * since long shows often omit `overview` after early episodes.
         */
        fun parseAniZip(data: Any?): Map<Int, EpisodeMeta> {
            val out = LinkedHashMap<Int, EpisodeMeta>()
            val episodes = (data as? Map<*, *>)?.get("episodes") as? Map<*, *> ?: return out
            for ((k, v) in episodes) {
                val n = k?.toString()?.toIntOrNull() ?: continue
                val map = v as? Map<*, *> ?: continue
                val meta = buildMeta(
                    title = aniZipTitle(map["title"]),
                    overview = map["overview"] ?: map["summary"],
                    image = map["image"],
                    rating = map["rating"],
                    runtime = map["runtime"] ?: map["length"],
                    airDate = map["airDate"] ?: map["airdate"],
                )
                if (meta != null) out[n] = meta
            }
            return out
        }

        /** `mappings.themoviedb_id` from an AniZip mappings payload, or null. */
        fun parseAniZipTmdbId(data: Any?): Int? {
            val mappings = (data as? Map<*, *>)?.get("mappings") as? Map<*, *> ?: return null
            val id = mappings["themoviedb_id"] ?: return null
            return if (id is Number) id.toInt() else id.toString().toIntOrNull()
        }

        /**
         * The TVDB/TMDB season this title belongs to, from an AniZip payload.
         *
         * Season 0 is specials and is never returned. Returns the lowest real
         * season present.
         */
        fun parseAniZipSeason(data: Any?): Int? {
            val episodes = (data as? Map<*, *>)?.get("episodes") as? Map<*, *> ?: return null
            var lowest: Int? = null
            for (v in episodes.values) {
                val map = v as? Map<*, *> ?: continue
                val n = (map["seasonNumber"] as? Number)?.toInt() ?: continue
                if (n <= 0) continue
                if (lowest == null || n < lowest) {
                    lowest = n
                }
            }
            return lowest
        }

        /**
         * Map a TMDB season's `episode_number` onto the absolute episode index
         * AniZip / our list use.
         */
        fun absoluteEpisodeNumber(
            seasonEpisodeNumber: Int,
            seasonEpisodeCount: Int,
            absoluteBase: Int,
            minNumInSeason: Int,
            maxNumInSeason: Int,
        ): Int {
            val usesAbsolute = minNumInSeason > 1 || maxNumInSeason > seasonEpisodeCount
            return if (usesAbsolute) seasonEpisodeNumber else absoluteBase + seasonEpisodeNumber
        }

        /**
         * TMDB season: `{ episodes: [ { episode_number, name, overview, still_path,
         * vote_average, runtime, air_date } ] }`.
         */
        fun parseTmdbSeason(data: Any?): Map<Int, EpisodeMeta> {
            val out = LinkedHashMap<Int, EpisodeMeta>()
            val episodes = (data as? Map<*, *>)?.get("episodes") as? List<*> ?: return out
            for (entry in episodes) {
                val e = entry as? Map<*, *> ?: continue
                val n = (e["episode_number"] as? Number)?.toInt() ?: continue
                val still = e["still_path"] as? String
                val meta = buildMeta(
                    title = e["name"],
                    overview = e["overview"],
                    image = if (!still.isNullOrEmpty()) "$TMDB_IMG$still" else null,
                    rating = e["vote_average"],
                    runtime = e["runtime"],
                    airDate = e["air_date"],
                )
                if (meta != null) out[n] = meta
            }
            return out
        }

        /** AniZip stores title as a language map (`{en, x-jat, ...}`) or plain string. */
        private fun aniZipTitle(title: Any?): Any? {
            if (title is Map<*, *>) {
                return title["en"] ?: title["x-jat"] ?: title["ja"]
            }
            return title
        }

        private fun cleanStr(value: Any?): String? {
            val s = value as? String ?: return null
            val trimmed = s.trim()
            return trimmed.ifEmpty { null }
        }

        /** Build an [EpisodeMeta]; return null when every field is empty. */
        private fun buildMeta(
            title: Any?,
            overview: Any?,
            image: Any?,
            rating: Any?,
            runtime: Any?,
            airDate: Any?,
        ): EpisodeMeta? {
            val t = cleanStr(title)
            val o = cleanStr(overview)
            val img = cleanStr(image)
            // AniZip rating is a string ("8.02"); TMDB vote_average is a num.
            val r = (rating as? Number)?.toDouble() ?: rating?.toString()?.toDoubleOrNull()
            val rt = (runtime as? Number)?.toInt() ?: runtime?.toString()?.toIntOrNull()
            val d = cleanStr(airDate)
            val rating0 = if (r != null && r > 0.0) r else null
            val runtime0 = if (rt != null && rt > 0) rt else null
            if (t == null && o == null && img == null && rating0 == null && runtime0 == null && d == null) {
                return null
            }
            return EpisodeMeta(
                title = t,
                overview = o,
                image = img,
                rating = rating0,
                runtime = runtime0,
                airDate = d,
            )
        }

        // The episode's integer number when it has one (skips half-episode 12.5s).
        private fun intNumber(e: Episode): Int? {
            val n = e.number ?: return null
            return if (n == n.roundToLong().toDouble()) n.toInt() else null
        }
    }
}

/**
 * Return a copy of [eps] where each episode carries the extras from [lookup]
 * (null → unchanged). The still and air date are filled ONLY when the source
 * left them empty, so a source's own per-episode data always wins. Titles land
 * in [Episode.metaTitle]; the UI decides whether to prefer it.
 */
fun mergeMeta(
    eps: List<Episode>,
    lookup: (Episode) -> EpisodeMeta?,
): List<Episode> {
    var changed = false
    val out = eps.map { e ->
        val m = lookup(e) ?: return@map e
        changed = true
        val noThumb = e.thumbnail.isNullOrEmpty()
        val noDate = e.date.isNullOrEmpty()
        e.copy(
            description = m.overview ?: e.description,
            metaTitle = m.title ?: e.metaTitle,
            thumbnail = if (noThumb) (m.image ?: e.thumbnail) else e.thumbnail,
            date = if (noDate) (m.airDate ?: e.date) else e.date,
            rating = m.rating ?: e.rating,
            runtimeMinutes = m.runtime ?: e.runtimeMinutes,
        )
    }
    return if (changed) out else eps
}
