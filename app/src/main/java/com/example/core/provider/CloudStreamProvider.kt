/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/cloudstream_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import android.util.Log
import com.example.core.models.BrowseMore
import com.example.core.models.CastMember
import com.example.core.models.Episode
import com.example.core.models.HomeSection
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaRelation
import com.example.core.models.ProviderInfo
import com.example.core.models.ProviderType
import com.example.core.models.SourceContainer
import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import com.example.core.models.dubBadgeLabel
import com.example.core.models.qualityBadgeLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "CloudStreamProvider"

/** CloudStream source types that map to [ProviderType.ANIME]. */
private val ANIME_TYPES: Set<String> = setOf("Anime", "AnimeMovie", "OVA")

/** CloudStream's `Qualities.Unknown.value` sentinel (rendered blank, never "400p"). */
private const val CS_QUALITY_UNKNOWN = 400

private val BARE_ORIGIN_REGEX = Regex("^https?://[^/]+$")

/** Result returned by [CloudStreamProvider.searchWithStatus]. */
data class CsSearchStatusResult(
    val items: List<MediaItem>,
    val error: String? = null,
)

/** Result returned by [CloudStreamProvider.pollVideoSources]. */
data class CsPolledSourcesResult(
    val sources: List<VideoSource>,
    val done: Boolean,
)

/** Parsed `(name, data)` tuple for a CloudStream `mainPage` category id. */
data class CsMainPageCategory(
    val name: String,
    val data: String,
)

/**
 * Native bridge contract replacing Flutter's `MethodChannel('zangetsu/cloudstream')`.
 * Implementations wire straight to the native `PluginHost` when `android/` host
 * bridges are migrated. Absent host degrades to safe empty/null values.
 */
interface CloudStreamHostBridge {
    suspend fun hasPluginSettings(apiName: String): Boolean = false
    suspend fun openPluginSettings(apiName: String) {}
    suspend fun resetPluginData(apiName: String): Boolean = false
    suspend fun liveMainUrl(apiName: String): String? = null

    suspend fun search(hostKey: String, query: String): List<Any?> = emptyList()
    suspend fun searchStatus(hostKey: String, query: String): Map<*, *>? = null
    suspend fun load(hostKey: String, url: String, category: String): Map<*, *>? = null
    suspend fun loadLinks(hostKey: String, data: String, fast: Boolean): Map<*, *>? = null
    suspend fun cancelLinks(hostKey: String, data: String) {}
    suspend fun pollLinks(hostKey: String, data: String): Map<*, *>? = null
    suspend fun getHome(hostKey: String): String? = null
    suspend fun getMainPagePaged(apiName: String, name: String, data: String, page: Int): List<Any?> = emptyList()

    suspend fun listSources(): List<Any?> = emptyList()
    suspend fun addRepo(url: String): Map<*, *>? = null
    suspend fun updateRepo(url: String): Map<*, *>? = null
    suspend fun deleteRepo(files: List<String>): List<Any?> = emptyList()
    suspend fun checkRepoUpdates(url: String): Map<*, *>? = null
    suspend fun updatePlugin(url: String, internalName: String, version: Int, repoUrl: String): List<Any?> = emptyList()
    suspend fun installPlugin(url: String, internalName: String, version: Int, repoUrl: String): List<Any?> = emptyList()
    suspend fun uninstallPlugin(internalName: String, url: String, repoUrl: String): List<Any?> = emptyList()

    /** Register native -> app callbacks (`onRepoAdded`, `onCfChallenge`). */
    fun setEventCallbacks(
        onRepoAdded: suspend (String) -> Unit,
        onCfChallenge: (Map<*, *>) -> Unit,
    ) {}
}

/**
 * Global hooks for CloudStream native host and app-mode integrations.
 */
object CloudStreamHooks {
    @Volatile
    var host: CloudStreamHostBridge? = null

    /** Wired to `AppMode.isTv` when `app_mode.dart` lands. */
    @Volatile
    var isTvProvider: () -> Boolean = { false }

    /** Default profile id used until `profile_scope.dart` lands. */
    const val DEFAULT_PROFILE_ID = "default"
}

/** Keeps the provider's category name and opaque data intact for pagination. */
fun csMainPageCategoryId(name: String, data: String): String =
    JSONArray().put(name).put(data).toString()

/** Parses a packed category id produced by [csMainPageCategoryId] (or legacy `"name data"`). */
fun csMainPageCategory(id: String): CsMainPageCategory {
    try {
        val parts = JSONArray(id)
        if (parts.length() == 2 && !parts.isNull(0) && !parts.isNull(1)) {
            val p0 = parts.opt(0)
            val p1 = parts.opt(1)
            if (p0 is String && p1 is String) {
                return CsMainPageCategory(name = p0, data = p1)
            }
        }
    } catch (_: JSONException) {
        // Accept category IDs produced by older app builds.
    }
    val separator = id.indexOf(' ')
    return if (separator < 0) {
        CsMainPageCategory(name = id, data = "")
    } else {
        CsMainPageCategory(
            name = id.substring(0, separator),
            data = id.substring(separator + 1),
        )
    }
}

/** Whether the CloudStream source [apiName] exposes its own settings UI. */
suspend fun csPluginHasSettings(apiName: String): Boolean = try {
    CloudStreamHooks.host?.hasPluginSettings(apiName) ?: false
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    false
}

/** Opens the CloudStream source [apiName]'s own settings UI in the host activity. */
suspend fun csPluginOpenSettings(apiName: String) {
    try {
        CloudStreamHooks.host?.openPluginSettings(apiName)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        // Safe no-op on failure.
    }
}

/** Clears the CloudStream source [apiName]'s own DataStore state and cookies. */
suspend fun csPluginResetData(apiName: String): Boolean = try {
    CloudStreamHooks.host?.resetPluginData(apiName) ?: false
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    false
}

/**
 * Reads the CloudStream source [apiName]'s current mutable `MainAPI.mainUrl`
 * off the loaded native plugin. Degrades to `null` when unavailable.
 */
suspend fun csPluginLiveMainUrl(apiName: String): String? = try {
    val url = CloudStreamHooks.host?.liveMainUrl(apiName)
    if (!url.isNullOrEmpty()) url else null
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    null
}

/**
 * Maps a CloudStream type string to [ProviderType]. Returns `null` when empty
 * so callers can fall back to a per-source default.
 */
internal fun typeFromCsType(csType: String?): ProviderType? {
    if (csType.isNullOrEmpty()) return null
    return if (ANIME_TYPES.contains(csType)) ProviderType.ANIME else ProviderType.MOVIE
}

/**
 * Per-repo cache-file tag matching native `RepoManager.repoTag`:
 * lowercase Java `String.hashCode()` formatted as unsigned lowercase hex.
 */
internal fun csRepoTag(repoUrl: String): String =
    Integer.toHexString(repoUrl.lowercase(Locale.ROOT).hashCode())

/**
 * Adapts a single installed CloudStream source to [BaseProvider] so it routes
 * through `SourceRepository` like a JS provider.
 */
class CloudStreamProvider(
    /** The bare CloudStream source name (no `cs:` prefix). */
    val name: String,
    val lang: String,
    val types: List<String>,
    /** The `.cs3` file id (`internalName@version` or `internalName@version@tag`). */
    val sourcePlugin: String? = null,
    /** True when another installed source shares this [name]. */
    val disambiguate: Boolean = false,
    /** Short repo label shown after [name] to tell same-named sources apart. */
    val repoLabel: String? = null,
    /** The plugin's own site (`MainAPI.mainUrl`), display/action-only. */
    val mainUrl: String = "",
) : BaseProvider {

    /**
     * Key passed to the native host. Bundle plugins register multiple sources
     * under one `.cs3` file id, so both are joined with [KEY_SEP].
     */
    val hostKey: String
        get() = if (!sourcePlugin.isNullOrEmpty()) "$sourcePlugin$KEY_SEP$name" else name

    override val sourceId: String
        get() = if (disambiguate && !sourcePlugin.isNullOrEmpty()) {
            "cs:$sourcePlugin"
        } else {
            "cs:$name"
        }

    override val displayName: String
        get() {
            val base = prettyName(name)
            return if (disambiguate) {
                "$base (${repoLabel ?: sourcePlugin!!.substringAfterLast('@')})"
            } else {
                base
            }
        }

    private val _providerType: ProviderType
        get() = if (types.any { ANIME_TYPES.contains(it) }) {
            ProviderType.ANIME
        } else {
            ProviderType.MOVIE
        }

    /** Public type accessor (anime vs movie/series) for UI bucketing. */
    val providerType: ProviderType
        get() = _providerType

    /**
     * Item-level type. An anime-only source never gets downgraded by a coarse
     * per-item `TvSeries`/`Movie` tag.
     */
    fun itemType(csType: String?): ProviderType {
        if (types.isNotEmpty() && types.all { ANIME_TYPES.contains(it) }) {
            return ProviderType.ANIME
        }
        return typeFromCsType(csType) ?: _providerType
    }

    override suspend fun getInfo(): ProviderInfo = ProviderInfo(
        name = name,
        lang = lang,
        baseUrl = mainUrl,
        type = _providerType,
    )

    override suspend fun search(
        query: String,
        page: Int,
        category: String,
    ): List<MediaItem> {
        val host = CloudStreamHooks.host ?: return emptyList()
        return try {
            host.search(hostKey, query).map { mediaItemFromMap(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] search failed for $name: ${e.message}")
            emptyList()
        }
    }

    /**
     * Status-reporting search for source health checks. Throws on hard host
     * failure so callers record it as an error.
     */
    suspend fun searchWithStatus(query: String): CsSearchStatusResult {
        val host = CloudStreamHooks.host ?: return CsSearchStatusResult(emptyList(), null)
        val raw = host.searchStatus(hostKey, query)
        val m = asMap(raw)
        val items = (m["items"] as? List<*>)?.map { mediaItemFromMap(it) } ?: emptyList()
        val rawErr = m["error"] as? String
        val error = if (!rawErr.isNullOrEmpty()) rawErr else null
        return CsSearchStatusResult(items = items, error = error)
    }

    override suspend fun getDetail(url: String, category: String): MediaDetail {
        val host = CloudStreamHooks.host ?: return MediaDetail(
            id = url,
            title = "",
            url = url,
            type = _providerType,
            sourceId = sourceId,
        )
        val m = asMap(host.load(hostKey, url, category))
        val episodes = buildList {
            val rawEps = m["episodes"]
            if (rawEps is List<*>) {
                for (e in rawEps) {
                    add(episodeFromMap(asMap(e)))
                }
            }
        }
        val csType = m["type"] as? String
        val ids = parseSyncIds(m["syncData"])
        val resolvedUrl = (m["url"] ?: url).toString()
        return MediaDetail(
            id = resolvedUrl,
            title = (m["name"] ?: "").toString(),
            cover = m["posterUrl"] as? String,
            url = resolvedUrl,
            description = m["plot"] as? String,
            episodes = episodes,
            year = (m["year"] as? Number)?.toInt()?.toString(),
            type = itemType(csType),
            sourceId = sourceId,
            isLive = csType == "Live" || m["live"] == true,
            subCount = (m["subCount"] as? Number)?.toInt(),
            dubCount = (m["dubCount"] as? Number)?.toInt(),
            malId = ids.malId,
            tmdbId = ids.tmdbId,
            tmdbIsTv = csTypeIsTv(csType),
            imdbId = ids.imdbId,
            castMembers = castFrom(m["actors"]),
            relations = relationsFrom(m["recommendations"]),
        )
    }

    override suspend fun getEpisodes(url: String, category: String): List<Episode> =
        getDetail(url, category).episodes

    override suspend fun getVideoSources(
        episodeUrl: String,
        fast: Boolean,
    ): List<VideoSource> {
        val host = CloudStreamHooks.host ?: return emptyList()
        val key = "$hostKey|$episodeUrl"
        inFlightLinks.add(key)
        return try {
            val raw = host.loadLinks(hostKey, episodeUrl, fast)
            val first = sourcesFromResult(raw)
            // Only keep polling for a slow source when the viewer picked it directly.
            val patient = isPatientLinks()
            if (fast && patient && first.isEmpty() && asMap(raw)["done"] == false) {
                for (i in 0 until 150) {
                    delay(400L)
                    val polled = pollVideoSources(episodeUrl)
                    if (polled.sources.isNotEmpty() || polled.done) return polled.sources
                }
            }
            first
        } finally {
            inFlightLinks.remove(key)
        }
    }

    /**
     * Reads links resolved so far for [episodeUrl] plus whether more may still arrive.
     * Never starts a new resolve.
     */
    suspend fun pollVideoSources(episodeUrl: String): CsPolledSourcesResult {
        val host = CloudStreamHooks.host
            ?: return CsPolledSourcesResult(sources = emptyList(), done = true)
        val raw = host.pollLinks(hostKey, episodeUrl)
        return CsPolledSourcesResult(
            sources = sourcesFromResult(raw),
            done = asMap(raw)["done"] != false,
        )
    }

    /**
     * Maps a native links payload into [VideoSource]s. Shared by one-shot resolve
     * and [pollVideoSources] so they cannot drift apart.
     */
    fun sourcesFromResult(raw: Any?): List<VideoSource> {
        val m = asMap(raw)
        val subtitles = buildList {
            val subsRaw = m["subtitles"]
            if (subsRaw is List<*>) {
                for (s in subsRaw) {
                    val sm = asMap(s)
                    val subUrl = (sm["url"] ?: "").toString()
                    if (subUrl.isEmpty()) continue
                    add(Subtitle(url = subUrl, lang = (sm["lang"] ?: "").toString()))
                }
            }
        }
        val sources = ArrayList<VideoSource>()
        val srcRaw = m["sources"]
        if (srcRaw is List<*>) {
            for (s in srcRaw) {
                val sm = asMap(s)
                val streamUrl = (sm["url"] ?: "").toString()
                if (streamUrl.isEmpty() || !isPlayableUrl(streamUrl)) continue

                val lower = streamUrl.lowercase(Locale.ROOT)
                val isTorrent = lower.startsWith("magnet:") || lower.endsWith(".torrent")
                val quality = (sm["quality"] as? Number)?.toInt() ?: 0
                val isM3u8 = sm["isM3u8"] == true

                var referer = (sm["referer"] ?: "").toString()
                if (BARE_ORIGIN_REGEX.matches(referer)) {
                    referer = "$referer/"
                }
                val headers = LinkedHashMap<String, String>()
                val rawHeaders = sm["headers"]
                if (rawHeaders is Map<*, *>) {
                    rawHeaders.forEach { (k, v) -> headers["$k"] = "$v" }
                }
                if (referer.isNotEmpty()) headers["Referer"] = referer

                val drmKid = (sm["drmKid"] as? String)?.trim()
                val drmKey = (sm["drmKey"] as? String)?.trim()

                sources.add(
                    VideoSource(
                        url = streamUrl,
                        quality = when (quality) {
                            0 -> "auto"
                            CS_QUALITY_UNKNOWN -> null
                            else -> "${quality}p"
                        },
                        label = sm["name"] as? String,
                        container = when {
                            isTorrent -> SourceContainer.TORRENT
                            isM3u8 -> SourceContainer.HLS
                            else -> SourceContainer.MP4
                        },
                        headers = if (isTorrent || headers.isEmpty()) null else headers,
                        subtitles = subtitles,
                        drmKid = if (!drmKid.isNullOrEmpty()) drmKid else null,
                        drmKey = if (!drmKey.isNullOrEmpty()) drmKey else null,
                    ),
                )
            }
        }
        return sources
    }

    override suspend fun popular(
        category: String,
        dateRange: Int,
        page: Int,
    ): List<MediaItem> = emptyList()

    private val homeMutex = Mutex()
    private var inflightHome: CompletableDeferred<List<HomeSection>?>? = null

    override suspend fun getHome(category: String): List<HomeSection>? {
        val existing: CompletableDeferred<List<HomeSection>?>?
        val created: CompletableDeferred<List<HomeSection>?>?
        homeMutex.withLock {
            existing = inflightHome
            if (existing != null) {
                created = null
            } else {
                created = CompletableDeferred()
                inflightHome = created
            }
        }
        if (existing != null) return existing.await()

        val deferred = created!!
        return try {
            val result = fetchHome()
            deferred.complete(result)
            result
        } catch (e: Throwable) {
            deferred.completeExceptionally(e)
            throw e
        } finally {
            homeMutex.withLock {
                if (inflightHome === deferred) inflightHome = null
            }
        }
    }

    private suspend fun fetchHome(): List<HomeSection>? {
        val host = CloudStreamHooks.host ?: return null
        val jsonStr = host.getHome(hostKey)
        if (jsonStr.isNullOrEmpty() || jsonStr == "[]") return null

        val rawList: List<Map<String, Any?>> = if (jsonStr.length > 20_000) {
            withContext(Dispatchers.Default) { decodeJsonObjectList(jsonStr) }
        } else {
            decodeJsonObjectList(jsonStr)
        }
        if (rawList.isEmpty()) return null

        val sections = ArrayList<HomeSection>()
        for (m in rawList) {
            val items = (m["items"] as? List<*>)?.map { mediaItemFromMap(it) } ?: emptyList()
            if (items.isEmpty()) continue
            val catName = (m["categoryName"] as? String) ?: ""
            val catData = (m["categoryData"] as? String) ?: ""
            val more = if (catName.isEmpty()) {
                null
            } else {
                BrowseMore(
                    sourceId = sourceId,
                    kind = "cs_mainpage",
                    categoryId = csMainPageCategoryId(catName, catData),
                )
            }
            sections.add(
                HomeSection(
                    title = (m["title"] ?: "").toString(),
                    items = items,
                    more = more,
                ),
            )
        }
        return sections.ifEmpty { null }
    }

    /** One further 1-based page of a CloudStream `mainPage` category for "See all". */
    suspend fun browseMainPage(categoryId: String, page: Int): List<MediaItem> {
        val host = CloudStreamHooks.host ?: return emptyList()
        val (catName, catData) = csMainPageCategory(categoryId)
        return try {
            host.getMainPagePaged(hostKey, catName, catData, page)
                .map { mediaItemFromMap(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "[cloudstream] browseMainPage failed for $catName p$page: ${e.message}")
            emptyList()
        }
    }

    // ── mapping helpers ───────────────────────────────────────────────────────

    private data class ParsedSyncIds(
        val malId: Int?,
        val tmdbId: Int?,
        val imdbId: String?,
    )

    private fun parseSyncIds(raw: Any?): ParsedSyncIds {
        var malId: Int? = null
        var tmdbId: Int? = null
        var imdbId: String? = null
        if (raw is Map<*, *>) {
            raw.forEach { (k, v) ->
                val key = k.toString().lowercase(Locale.ROOT)
                val valStr = v?.toString().orEmpty()
                if (valStr.isEmpty()) return@forEach
                when {
                    key.contains("imdb") -> imdbId = valStr
                    key.contains("tmdb") -> tmdbId = valStr.toIntOrNull() ?: tmdbId
                    key.contains("anilist") -> Unit // AniList sync keys off malId on MediaDetail.
                    key.contains("mal") -> malId = valStr.toIntOrNull() ?: malId
                }
            }
        }
        return ParsedSyncIds(malId = malId, tmdbId = tmdbId, imdbId = imdbId)
    }

    private fun csTypeIsTv(csType: String?): Boolean = when (csType) {
        "Movie", "AnimeMovie", "Torrent" -> false
        else -> true
    }

    private fun castFrom(raw: Any?): List<CastMember> {
        if (raw !is List<*>) return emptyList()
        val out = ArrayList<CastMember>()
        for (a in raw) {
            val am = asMap(a)
            val actorName = (am["name"] ?: "").toString()
            if (actorName.isEmpty()) continue
            val role = am["role"] as? String
            val image = am["image"] as? String
            out.add(
                CastMember(
                    name = actorName,
                    role = if (!role.isNullOrEmpty()) role else null,
                    photo = if (!image.isNullOrEmpty()) image else null,
                ),
            )
        }
        return out
    }

    private fun relationsFrom(raw: Any?): List<MediaRelation> {
        if (raw !is List<*>) return emptyList()
        val out = ArrayList<MediaRelation>()
        for (r in raw) {
            val rm = asMap(r)
            val title = (rm["name"] ?: "").toString()
            if (title.isEmpty()) continue
            out.add(
                MediaRelation(
                    title = title,
                    cover = rm["posterUrl"] as? String,
                    relation = "Recommended",
                ),
            )
        }
        return out
    }

    private fun mediaItemFromMap(raw: Any?): MediaItem {
        val m = asMap(raw)
        val url = (m["url"] ?: "").toString()
        val ph = m["posterHeaders"]
        val coverHeaders = if (ph is Map<*, *>) {
            LinkedHashMap<String, String>(ph.size).apply {
                ph.forEach { (k, v) -> put("$k", "$v") }
            }
        } else {
            null
        }
        val dubStatusRaw = (m["dubStatus"] as? List<*>)?.map { "$it" }
        return MediaItem(
            id = url,
            title = (m["name"] ?: "").toString(),
            cover = m["posterUrl"] as? String,
            coverHeaders = coverHeaders,
            url = url,
            type = itemType(m["type"] as? String),
            sourceId = sourceId,
            quality = qualityBadgeLabel(m["quality"] as? String),
            dubBadge = dubBadgeLabel(dubStatusRaw),
        )
    }

    private fun episodeFromMap(e: Map<String, Any?>): Episode {
        val season = (e["season"] as? Number)?.toInt()
        val episode = (e["episode"] as? Number)?.toInt()
        val id = if (season != null || episode != null) {
            "S${season ?: 0}E${episode ?: 0}"
        } else {
            (e["data"] ?: "").toString()
        }
        return Episode(
            id = id,
            title = (e["name"] ?: "").toString(),
            number = episode?.toDouble(),
            url = (e["data"] ?: "").toString(),
            thumbnail = e["posterUrl"] as? String,
            season = season,
        )
    }

    companion object {
        /** Control char joining `.cs3` file id and source name in [hostKey]. */
        const val KEY_SEP: String = "\u0001"

        private val inFlightLinks: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Tells the native host to drop every in-flight links hunt (best-effort). */
        suspend fun cancelInFlightLinks() {
            val host = CloudStreamHooks.host ?: return
            if (inFlightLinks.isEmpty()) return
            val keys = inFlightLinks.toList()
            inFlightLinks.clear()
            for (key in keys) {
                val sep = key.indexOf('|')
                if (sep <= 0) continue
                try {
                    host.cancelLinks(key.substring(0, sep), key.substring(sep + 1))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort: failed cancel just lets that hunt run its cap out.
                }
            }
        }

        internal fun isPlayableUrl(url: String): Boolean {
            val lower = url.lowercase(Locale.ROOT)
            return lower.startsWith("http://") ||
                lower.startsWith("https://") ||
                lower.startsWith("magnet:") ||
                lower.startsWith("file:") ||
                lower.endsWith(".torrent")
        }

        internal fun prettyName(n: String): String {
            if (n.startsWith("http://") || n.startsWith("https://")) {
                try {
                    val host = URI(n).host
                    if (!host.isNullOrEmpty()) return host
                } catch (_: Throwable) {
                    // Fall back to raw name.
                }
            }
            return n
        }
    }
}

internal fun asMap(raw: Any?): Map<String, Any?> {
    if (raw !is Map<*, *>) return emptyMap()
    val out = LinkedHashMap<String, Any?>(raw.size)
    raw.forEach { (k, v) ->
        if (k != null) out[k.toString()] = v
    }
    return out
}

private fun decodeJsonObjectList(jsonStr: String): List<Map<String, Any?>> {
    val arr = JSONArray(jsonStr)
    val out = ArrayList<Map<String, Any?>>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.opt(i)
        if (obj is JSONObject) out.add(jsonObjectToMap(obj))
    }
    return out
}

private fun jsonValueToKotlin(v: Any?): Any? = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> jsonObjectToMap(v)
    is JSONArray -> List(v.length()) { idx -> jsonValueToKotlin(v.opt(idx)) }
    else -> v
}

private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>(obj.length())
    val keys = obj.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        out[k] = jsonValueToKotlin(obj.opt(k))
    }
    return out
}
