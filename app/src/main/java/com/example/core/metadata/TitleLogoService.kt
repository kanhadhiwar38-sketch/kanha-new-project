/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/title_logo_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import com.example.core.hive.SafeBox
import com.example.core.hive.closeBox
import com.example.core.hive.hiveBoxDir
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private data class TmdbImages(
    val logo: String? = null,
    val banner: String? = null,
)

/**
 * Best-effort TMDB "title logo" (stylized title-art PNG) and backdrop
 * ("banner") for a hero item.
 *
 * Two-level cache:
 * - in-memory (per session; `""` means genuine "no image")
 * - [SafeBox] persisted (`logo_cache` / `tmdb_banner_cache_v4`)
 *
 * Only RESOLVED results are cached; transient network failures are NOT cached
 * so later attempts can recover.
 */
class TitleLogoService(
    baseClient: OkHttpClient,
    private val addonLogoFor: (suspend (MediaItem) -> String?)? = null,
    moshi: Moshi = Moshi.Builder().build(),
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .callTimeout(LOOKUP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .connectTimeout(LOOKUP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(LOOKUP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
    )

    private val mem = ConcurrentHashMap<String, String>() // "" = known "no logo"
    private val bannerMem = ConcurrentHashMap<String, String>() // "" = known "no backdrop"
    private val failedAddonLogos: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private val stremioLookups = ConcurrentHashMap<String, Deferred<String?>>()
    private val tmdbLookups = ConcurrentHashMap<String, Deferred<TmdbImages>>()
    private val posterLogoMutex = Mutex()

    @Volatile
    private var boxRef: SafeBox? = null

    @Volatile
    private var bannerBoxRef: SafeBox? = null

    private val box: SafeBox
        get() = boxRef ?: openBoxSafelyBlocking(LOGO_BOX_NAME).also { boxRef = it }

    private val bannerBox: SafeBox
        get() = bannerBoxRef ?: openBoxSafelyBlocking(BANNER_BOX_NAME).also { bannerBoxRef = it }

    /**
     * Warm logos for the hero carousel sequentially so it never bursts TMDB
     * requests or trips rate limits.
     */
    suspend fun prefetch(items: List<MediaItem>) {
        for (it in items) {
            if (it.sourceId == stremioSourceId && imageUrl(it.titleLogo) == null) {
                continue
            }
            try {
                logoFor(it)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // best-effort
            }
        }
    }

    /** Reuse title artwork during playback startup without a metadata request. */
    fun cachedLogoFor(item: MediaItem): String? {
        fun read(key: String): String? =
            mem[key] ?: if (isBoxOpen(LOGO_BOX_NAME)) box.getString(key) else null

        if (item.sourceId == stremioSourceId) {
            val resolvedId = stremioRefMediaIdResolver?.invoke(item.url) ?: item.id
            val logo = imageUrl(item.titleLogo)
                ?: imageUrl(read("stremio-title:$resolvedId"))
                ?: imageUrl(read("stremio-title:${item.id}"))
            if (logo != null && !failedAddonLogos.contains(logo)) return logo
        }

        if (item.tmdbId == null) {
            val show = zmShowResolver?.invoke(item.url)
            if (show != null && show.first.startsWith("tmdb:")) {
                val id = show.first.substring(5).toIntOrNull()
                if (id != null) {
                    return imageUrl(read("id:$id:${show.second}"))
                }
            }
        }
        return imageUrl(read(cacheKey(item)))
    }

    suspend fun logoFor(item: MediaItem): String? {
        if (item.sourceId != stremioSourceId) return tmdbLogoFor(item)
        val key = "${item.id}|${item.titleLogo.orEmpty()}"
        val ours = CompletableDeferred<String?>()
        val existing = stremioLookups.putIfAbsent(key, ours)
        if (existing != null) return existing.await()
        return try {
            val result = stremioLogoFor(item)
            ours.complete(result)
            result
        } catch (ce: CancellationException) {
            ours.cancel(ce)
            throw ce
        } catch (_: Throwable) {
            ours.complete(null)
            null
        } finally {
            stremioLookups.remove(key, ours)
        }
    }

    private suspend fun stremioLogoFor(item: MediaItem): String? {
        val addonKey = "stremio-title:${item.id}"
        val cached = mem[addonKey] ?: if (isBoxOpen(LOGO_BOX_NAME)) box.getString(addonKey) else null
        var addonLogo = imageUrl(item.titleLogo) ?: cached
        if (addonLogo == null && addonLogoFor != null) {
            addonLogo = try {
                withTimeout(LOOKUP_TIMEOUT_MS) {
                    imageUrl(addonLogoFor.invoke(item))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Missing addon metadata still permits the existing TMDB fallback.
                null
            }
        }
        if (addonLogo != null && !failedAddonLogos.contains(addonLogo)) {
            mem[addonKey] = addonLogo
            if (cached != addonLogo && isBoxOpen(LOGO_BOX_NAME)) {
                try {
                    box.put(addonKey, addonLogo)
                } catch (_: Throwable) {
                    // A disposable cache must not hide an available logo.
                }
            }
            return addonLogo
        }
        return tmdbLogoFor(item)
    }

    /** Only a failed addon image may trigger the TMDB fallback. */
    suspend fun fallbackFor(item: MediaItem, failedUrl: String): String? {
        if (item.sourceId != stremioSourceId) return null
        val key = "stremio-title:${item.id}"
        val addonLogo = imageUrl(item.titleLogo)
            ?: mem[key]
            ?: if (isBoxOpen(LOGO_BOX_NAME)) box.getString(key) else null
        if (addonLogo != failedUrl) return null
        failedAddonLogos.add(failedUrl)
        val fallback = logoFor(item)
        return if (fallback == failedUrl) null else fallback
    }

    private suspend fun tmdbLogoFor(item: MediaItem): String? {
        val key = cacheKey(item)
        val cached = mem[key] ?: box.getString(key)
        if (cached != null) {
            mem[key] = cached
            return cached.ifEmpty { null }
        }
        return try {
            val url = images(item, key).logo
            // Cache the resolved result (a URL, or "" for a genuine "no logo").
            mem[key] = url.orEmpty()
            if (url != null) box.put(key, url)
            url
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Network error — do NOT cache so a later attempt can retry.
            null
        }
    }

    /**
     * TMDB backdrop ("banner") for an item whose own art is missing or weak.
     * Shares the in-flight `/images` call with [logoFor].
     */
    suspend fun bannerFor(item: MediaItem): String? {
        val key = cacheKey(item)
        val cached = bannerMem[key] ?: bannerBox.getString(key)
        if (cached != null) {
            bannerMem[key] = cached
            return cached.ifEmpty { null }
        }
        return try {
            val url = images(item, key).banner
            bannerMem[key] = url.orEmpty()
            if (url != null) bannerBox.put(key, url)
            url
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Poster grids can build many cards at once. Keep their opt-in logo
     * lookups sequential so a large grid doesn't burst TMDB requests.
     */
    suspend fun logoForPoster(item: MediaItem): String? = posterLogoMutex.withLock {
        logoFor(item)
    }

    private suspend fun images(item: MediaItem, key: String): TmdbImages {
        val ours = CompletableDeferred<TmdbImages>()
        val existing = tmdbLookups.putIfAbsent(key, ours)
        if (existing != null) return existing.await()
        return try {
            val result = withTimeout(LOOKUP_TIMEOUT_MS) { fetchImages(item) }
            ours.complete(result)
            result
        } catch (ce: CancellationException) {
            ours.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            ours.completeExceptionally(t)
            throw t
        } finally {
            tmdbLookups.remove(key, ours)
        }
    }

    private suspend fun fetchImages(item: MediaItem): TmdbImages {
        var id = item.tmdbId
        var isTv = isTvItem(item)
        if (id == null) {
            val q = (item.englishTitle ?: item.title).trim()
            if (q.isEmpty()) return TmdbImages()
            val search = getJson("$tmdbApiBase/search/multi", mapOf("query" to q))
            val results = search?.get("results") as? List<*> ?: return TmdbImages()
            // For anime, scan every result for a TV match before settling on movie.
            val preferTv = item.type == ProviderType.ANIME
            var movie: Map<*, *>? = null
            for (entry in results) {
                val r = entry as? Map<*, *> ?: continue
                val mt = r["media_type"]
                if (mt == "tv") {
                    id = (r["id"] as? Number)?.toInt()
                    isTv = true
                    break
                }
                if (mt == "movie") {
                    if (movie == null) movie = r
                    if (!preferTv) break
                }
            }
            if (id == null && movie != null) {
                id = (movie["id"] as? Number)?.toInt()
                isTv = false
            }
            if (id == null) return TmdbImages()
        }

        val kind = if (isTv) "tv" else "movie"
        val data = getJson(
            "$tmdbApiBase/$kind/$id/images",
            mapOf("include_image_language" to "en,null"),
        ) ?: emptyMap()

        val imageBase = StreamingService.tmdbImageBase
        val logos = data["logos"] as? List<*>
        var logo: String? = null
        if (logos != null) {
            // Prefer an English logo; else the first available.
            var best: Map<*, *>? = null
            for (entry in logos) {
                val l = entry as? Map<*, *> ?: continue
                if (l["iso_639_1"] == "en") {
                    best = l
                    break
                }
                if (best == null) best = l
            }
            val path = best?.get("file_path") as? String
            if (!path.isNullOrEmpty()) logo = "$imageBase/w500$path"
        }

        fun lead(list: Any?, textless: Boolean = false): String? {
            val items = list as? List<*> ?: return null
            if (items.isEmpty()) return null
            var pick: Any? = items.first()
            if (textless) {
                for (e in items) {
                    if (e is Map<*, *> && e["iso_639_1"] == null) {
                        pick = e
                        break
                    }
                }
            }
            val path = (pick as? Map<*, *>)?.get("file_path") as? String
            return if (!path.isNullOrEmpty()) "$imageBase/original$path" else null
        }

        val banner = lead(data["backdrops"], textless = true) ?: lead(data["posters"])
        return TmdbImages(logo = logo, banner = banner)
    }

    private suspend fun getJson(url: String, query: Map<String, String>): Map<String, Any?>? =
        withContext(Dispatchers.IO) {
            val httpUrl = url.toHttpUrlOrNull()?.newBuilder()?.apply {
                for ((k, v) in query) addQueryParameter(k, v)
            }?.build() ?: return@withContext null

            val req = Request.Builder().url(httpUrl).get().build()
            client.newCall(req).execute().use { res ->
                if (res.code >= 500) return@withContext null
                val body = res.body?.string() ?: return@withContext null
                mapAdapter.fromJson(body)
            }
        }

    companion object {
        const val LOGO_BOX_NAME = "logo_cache"

        // Bumped whenever cached banner shape changes (v2: w780→original;
        // v3: poster over backdrop; v4: plain backdrop first again).
        const val BANNER_BOX_NAME = "tmdb_banner_cache_v4"

        private const val LOOKUP_TIMEOUT_MS = 5_000L
        private const val INIT_TIMEOUT_MS = 6_000L

        /** Overridden by `Tmdb.BASE` once `lib/core/metadata/tmdb.dart` is migrated. */
        internal var tmdbApiBase: String = "https://api.themoviedb.org/3"

        /** Hook wired to `stremioSourceId` once `lib/core/stremio/stremio_ref.dart` lands. */
        @Volatile
        var stremioSourceId: String = "stremio"

        /** Hook wired to `StremioRef.isRef`/`parse`/`stremioMediaId` once migrated. */
        @Volatile
        var stremioRefMediaIdResolver: ((url: String) -> String?)? = null

        /**
         * Hook wired to `ZmodeIds.parseShow(url)?.let { it.id to (it.kind == ZKind.tv) }`
         * once `lib/core/zmode/zmode_ids.dart` lands.
         */
        @Volatile
        var zmShowResolver: ((url: String) -> Pair<String, Boolean>?)? = null

        /**
         * Open the persisted caches. Call once in `initDependencies` before use.
         *
         * Resilient: disposable caches are deleted and reopened fresh on any
         * failure or timeout so a corrupt file never blocks boot.
         */
        suspend fun init() {
            for (boxName in listOf(LOGO_BOX_NAME, BANNER_BOX_NAME)) {
                try {
                    withTimeout(INIT_TIMEOUT_MS) { openBoxSafely(boxName) }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    try {
                        closeBox(boxName)
                        val dir = hiveBoxDir
                        if (dir != null) {
                            File(dir, "${boxName.lowercase()}.hive").delete()
                        }
                    } catch (_: Throwable) {
                    }
                    try {
                        openBoxSafely(boxName)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        private fun imageUrl(value: String?): String? {
            val text = value?.trim() ?: return null
            val uri = text.toHttpUrlOrNull() ?: return null
            return if (uri.host.isNotEmpty() && (uri.scheme == "https" || uri.scheme == "http")) {
                text
            } else {
                null
            }
        }

        private fun isTvItem(item: MediaItem): Boolean =
            item.tmdbIsTv || zmShowResolver?.invoke(item.url)?.second == true

        private fun cacheKey(item: MediaItem): String =
            if (item.tmdbId != null) {
                "id:${item.tmdbId}:${isTvItem(item)}"
            } else {
                "q:${(item.englishTitle ?: item.title).lowercase()}"
            }
    }
}
