/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/simkl_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

import android.net.Uri
import android.util.Log
import com.example.core.anilist.AniListApi
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.roundToInt

/**
 * Bridge hook wired to `SimklCatalogue.rememberSimklId` once
 * `lib/core/zmode/simkl_catalogue.dart` lands.
 */
object SimklCatalogueHooks {
    @Volatile
    var rememberSimklId: (tmdbId: Int, simklId: Int) -> Unit = { _, _ -> }
}

/**
 * Simkl tracker (movies + TV + anime). OAuth2 authorization-code with client
 * secret; tokens don't expire.
 */
class SimklService(
    private val client: OkHttpClient,
    private val isTv: Boolean = false,
) : BaseTrackerListenable(), Tracker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playbackMutex = Mutex()
    private var linkJob: Job? = null
    @Volatile
    private var pending: CompletableDeferred<Boolean>? = null
    @Volatile
    private var listCache: List<TrackerListItem>? = null
    @Volatile
    private var listCacheAtMs: Long? = null

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    init {
        if (!isTv) {
            linkJob = scope.launch {
                TrackerDeepLinkBus.links.collect { uri -> onLink(uri) }
            }
            TrackerDeepLinkBus.initialUri?.let { uri ->
                if (uri.scheme == TrackerOAuthConfig.REDIRECT_SCHEME &&
                    uri.host == TrackerOAuthConfig.SIMKL_REDIRECT_HOST
                ) {
                    TrackerDeepLinkBus.consumeInitialUri()
                    scope.launch { onLink(uri) }
                }
            }
        }
    }

    override val displayName: String = "Simkl"
    override val supportsReading: Boolean = false
    override val isConnected: Boolean
        get() = !(box["accessToken"] as? String).isNullOrEmpty() && box["viewerName"] != null
    override val viewerName: String?
        get() = box["viewerName"] as? String
    override val viewerAvatar: String?
        get() = box["viewerAvatar"] as? String
    override var autoSync: Boolean
        get() = (box["autoSync"] as? Boolean) ?: true
        set(value) {
            box.put("autoSync", value)
            notifyListeners()
        }

    fun dispose() {
        linkJob?.cancel()
        linkJob = null
    }

    // ── OAuth (authorization code + secret) ────────────────────────────────────

    override suspend fun connect(): Boolean {
        val clientId = TrackerOAuthConfig.simklClientId
        if (clientId.isEmpty()) {
            Log.w(TAG, "SIMKL_CLIENT_ID is not configured")
            return false
        }
        val url =
            "https://simkl.com/oauth/authorize?response_type=code" +
                "&client_id=$clientId" +
                "&redirect_uri=${URLEncoder.encode(TrackerOAuthConfig.SIMKL_REDIRECT_URI, "UTF-8")}"
        val deferred = CompletableDeferred<Boolean>()
        pending = deferred
        val ok = TrackerPlatformHooks.launchExternalUrl(url)
        if (!ok) {
            pending = null
            return false
        }
        return try {
            withTimeoutOrNull(OAUTH_TIMEOUT_MS) { deferred.await() } ?: false
        } finally {
            if (pending === deferred) pending = null
        }
    }

    internal suspend fun onLink(uri: Uri) {
        if (uri.scheme != TrackerOAuthConfig.REDIRECT_SCHEME ||
            uri.host != TrackerOAuthConfig.SIMKL_REDIRECT_HOST
        ) {
            return
        }
        handleRedirect(uri)
    }

    private suspend fun handleRedirect(uri: Uri) {
        val code = uri.getQueryParameter("code")
        val clientId = TrackerOAuthConfig.simklClientId
        val clientSecret = TrackerOAuthConfig.simklClientSecret
        if (code.isNullOrEmpty() || clientId.isEmpty() || clientSecret.isEmpty()) {
            resolvePending(false)
            return
        }
        try {
            val payload = JSONObject(
                mapOf(
                    "code" to code,
                    "client_id" to clientId,
                    "client_secret" to clientSecret,
                    "redirect_uri" to TrackerOAuthConfig.SIMKL_REDIRECT_URI,
                    "grant_type" to "authorization_code",
                ),
            ).toString()
            val req = Request.Builder()
                .url("$API/oauth/token")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val data = executeJsonObject(req)
            val token = data?.get("access_token") as? String
            if (token.isNullOrEmpty()) {
                resolvePending(false)
                return
            }
            box.put("accessToken", token)
            fetchViewer()
            notifyListeners()
            resolvePending(viewerName != null)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            resolvePending(false)
        }
    }

    private fun resolvePending(ok: Boolean) {
        val p = pending
        pending = null
        if (p != null && !p.isCompleted) p.complete(ok)
    }

    private suspend fun fetchViewer() {
        try {
            val req = authorizedRequest("$API/users/settings")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val d = executeJsonObject(req) ?: return
            val user = d["user"] as? Map<*, *> ?: return
            if (user["name"] != null) {
                box.put("viewerName", "${user["name"]}")
                val av = user["avatar"] as? String
                if (av != null) box.put("viewerAvatar", av)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    override suspend fun disconnect() {
        box.deleteAll(listOf("accessToken", "viewerName", "viewerAvatar"))
        invalidateListCache()
        notifyListeners()
    }

    // ── Helpers & HTTP ─────────────────────────────────────────────────────────

    private data class SimklTarget(val bucket: String, val ids: Map<String, Any?>)

    private fun target(
        malId: Int?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
    ): SimklTarget? {
        val ids = linkedMapOf<String, Any?>()
        if (malId != null) ids["mal"] = "$malId"
        if (tmdbId != null) ids["tmdb"] = "$tmdbId"
        if (!imdbId.isNullOrEmpty()) ids["imdb"] = imdbId
        if (ids.isEmpty()) return null
        val bucket = if (malId != null || tmdbIsTv) "shows" else "movies"
        return SimklTarget(bucket = bucket, ids = ids)
    }

    private fun authorizedRequest(url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
        .header("simkl-api-key", TrackerOAuthConfig.simklClientId)
        .header("Content-Type", "application/json")

    private suspend fun post(path: String, body: Map<String, Any?>): Boolean {
        val payload = toJsonObject(body).toString()
        val req = authorizedRequest("$API$path")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(req).execute().use { res ->
                    val code = res.code
                    val ok = code < 300 || (path.startsWith("/scrobble/") && code == 409)
                    if (!ok) {
                        val raw = res.body?.string().orEmpty()
                        Log.w(TAG, "[simkl] POST $path -> $code $raw")
                    }
                    ok
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "[simkl] POST $path failed: $t")
                false
            }
        }
    }

    private fun bodyFor(t: SimklTarget, obj: Map<String, Any?>): Map<String, Any?> = linkedMapOf(
        "movies" to if (t.bucket == "movies") listOf(obj) else emptyList<Any>(),
        "shows" to if (t.bucket == "shows") listOf(obj) else emptyList<Any>(),
    )

    private suspend fun addToList(t: SimklTarget?, simklStatus: String) {
        if (t == null) return
        post(
            "/sync/add-to-list",
            bodyFor(t, linkedMapOf("ids" to t.ids, "to" to simklStatus)),
        )
    }

    fun playbackSession(
        malId: Int? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        episode: Int? = null,
        season: Int? = null,
        seasonEpisode: Int? = null,
        allowed: () -> Boolean,
    ): SimklPlaybackSession? {
        if (!isConnected || !autoSync || !allowed()) return null
        val body = playbackBody(
            malId = malId,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            imdbId = imdbId,
            episode = episode,
            season = season,
            seasonEpisode = seasonEpisode,
        ) ?: return null
        val token = box["accessToken"]
        return SimklPlaybackSession { action, progress ->
            scope.launch {
                playbackMutex.withLock {
                    if (!isConnected || !autoSync || !allowed() || token != box["accessToken"]) {
                        return@withLock
                    }
                    val reqBody = LinkedHashMap(body).apply { put("progress", progress) }
                    post("/scrobble/$action", reqBody)
                    if (action != "start") invalidateListCache()
                }
            }
        }
    }

    override suspend fun markWatching(
        malId: Int?,
        title: String?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
        kind: MediaKind,
    ) {
        invalidateListCache()
        if (kind == MediaKind.MANGA) return
        if (!isConnected || !autoSync) return
        val hasMovieId = tmdbId != null || !imdbId.isNullOrEmpty()
        if (malId == null && !tmdbIsTv && hasMovieId) return
        addToList(target(malId, tmdbId, tmdbIsTv, imdbId), "watching")
    }

    override suspend fun scrobble(
        malId: Int?,
        title: String?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
        episode: Int,
        season: Int?,
        seasonEpisode: Int?,
        kind: MediaKind,
        novel: Boolean,
    ) {
        invalidateListCache()
        if (kind == MediaKind.MANGA) return
        if (!isConnected || !autoSync || episode <= 0) return
        val t = target(malId, tmdbId, tmdbIsTv, imdbId) ?: return
        val isMovie = t.bucket == "movies"
        val obj = if (isMovie) {
            linkedMapOf<String, Any?>("ids" to t.ids)
        } else {
            linkedMapOf<String, Any?>("ids" to t.ids).apply {
                putAll(watchedBody(episode, season, seasonEpisode, malId))
            }
        }
        val ok = post("/sync/history", bodyFor(t, obj))
        Log.d(
            TAG,
            "[simkl] scrobble ${t.ids} " +
                "${if (obj.containsKey("seasons")) "s${season}e1-$seasonEpisode" else "e1-$episode"} " +
                "${if (obj.containsKey("seasons")) "(seasoned" else "(flat"}" +
                "${if (obj.containsKey("seasons") && seasonEpisode != episode) ", source e$episode)" else ")"} " +
                "-> ${if (ok) "ok" else "rejected"}",
        )
    }

    override suspend fun setStatus(
        malId: Int?,
        title: String?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
        status: WatchStatus,
        kind: MediaKind,
    ) {
        invalidateListCache()
        if (kind == MediaKind.MANGA) return
        if (!isConnected) return
        addToList(target(malId, tmdbId, tmdbIsTv, imdbId), status.simkl)
    }

    override suspend fun removeFromList(
        malId: Int?,
        title: String?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
        pinnedId: String?,
        kind: MediaKind,
    ) {
        invalidateListCache()
        if (kind == MediaKind.MANGA) return
        if (!isConnected) return
        val pinned = pinnedId?.toIntOrNull()
        val t = if (pinned != null) {
            SimklTarget("shows", linkedMapOf("simkl" to "$pinned"))
        } else {
            target(malId, tmdbId, tmdbIsTv, imdbId)
        } ?: return
        post("/sync/history/remove", bodyFor(t, linkedMapOf("ids" to t.ids)))
    }

    // ── Library read-back ──────────────────────────────────────────────────────

    fun invalidateListCache() {
        listCache = null
        listCacheAtMs = null
    }

    override suspend fun fetchList(): List<TrackerListItem> {
        if (!isConnected) return emptyList()
        val hit = listCache
        val at = listCacheAtMs
        if (hit != null && listCacheFresh(at, System.currentTimeMillis())) return hit
        return try {
            val req = authorizedRequest("$API/sync/all-items?extended=full").get().build()
            val data = executeJsonObject(req) ?: return emptyList()
            val out = ArrayList<TrackerListItem>()

            fun parseBucket(
                list: Any?,
                type: ProviderType,
                anime: Boolean,
                isTvBucket: Boolean,
            ) {
                val rows = list as? List<*> ?: return
                for (rawEntry in rows) {
                    val e = rawEntry as? Map<*, *> ?: continue
                    val status = statusFromSimkl(e["status"] as? String) ?: continue
                    val media = (e["show"] as? Map<*, *>)
                        ?: (e["movie"] as? Map<*, *>)
                        ?: e
                    val ids = (media["ids"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                    val simklId = asInt(ids["simkl"] ?: ids["simkl_id"])
                    val malId = if (anime) asInt(ids["mal"]) else null
                    val tmdbId = if (anime) null else asInt(ids["tmdb"])
                    if (tmdbId != null && simklId != null) {
                        SimklCatalogueHooks.rememberSimklId(tmdbId, simklId)
                    }
                    val title = (media["title"] as? String) ?: (e["title"] as? String) ?: "Unknown"
                    val rawScore = asDouble(e["user_rating"])
                    val score = if (rawScore == null || rawScore <= 0.0) null else rawScore
                    val updatedRaw = (e["last_watched_at"] ?: e["added_to_watchlist_at"])?.toString()
                    out.add(
                        TrackerListItem(
                            updatedAtMs = parseIsoDateToEpochMs(updatedRaw),
                            item = MediaItem(
                                id = "tracker:simkl:${simklId ?: malId ?: tmdbId ?: out.size}",
                                title = title,
                                cover = posterUrl(media["poster"]),
                                url = "",
                                type = type,
                                sourceId = "",
                                malId = malId,
                                tmdbId = tmdbId,
                                tmdbIsTv = isTvBucket,
                            ),
                            status = status,
                            progress = asInt(e["watched_episodes_count"]),
                            score = score,
                            tmdbIsTv = isTvBucket,
                            totalEpisodes = asInt(e["total_episodes_count"] ?: media["total_episodes_count"]),
                        ),
                    )
                }
            }

            parseBucket(data["anime"], type = ProviderType.ANIME, anime = true, isTvBucket = false)
            parseBucket(data["shows"], type = ProviderType.MOVIE, anime = false, isTvBucket = true)
            parseBucket(data["movies"], type = ProviderType.MOVIE, anime = false, isTvBucket = false)
            listCache = out
            listCacheAtMs = System.currentTimeMillis()
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "[simkl] fetchList failed: $t")
            emptyList()
        }
    }

    override suspend fun fetchEntry(
        malId: Int?,
        title: String?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
        pinnedId: String?,
        kind: MediaKind,
        novel: Boolean,
    ): TrackerEntry? {
        if (kind == MediaKind.MANGA) return null
        if (!isConnected) return null
        val pinned = pinnedId?.toIntOrNull()
        if (malId == null && pinned == null && tmdbId == null) return null
        val list = fetchList()
        for (it in list) {
            val matchesMal = malId != null && it.item.malId == malId
            val matchesPinned = pinned != null && it.item.id == "tracker:simkl:$pinned"
            val matchesTmdb = tmdbId != null && it.item.tmdbId == tmdbId && it.tmdbIsTv == tmdbIsTv
            if (matchesMal || matchesPinned || matchesTmdb) {
                val prefix = "tracker:simkl:"
                val simklId = if (it.item.id.startsWith(prefix)) it.item.id.substring(prefix.length) else null
                val pathSegment = when {
                    matchesMal || malId != null -> "anime"
                    it.tmdbIsTv -> "tv"
                    else -> "movies"
                }
                return TrackerEntry(
                    trackerName = displayName,
                    onList = true,
                    url = simklId?.let { id -> "https://simkl.com/$pathSegment/$id" },
                    title = it.item.title,
                    status = it.status,
                    score = it.score,
                    progress = it.progress,
                )
            }
        }
        return null
    }

    override suspend fun updateEntry(
        malId: Int?,
        title: String?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
        pinnedId: String?,
        status: WatchStatus?,
        score: Double?,
        progress: Int?,
        isPrivate: Boolean?,
        kind: MediaKind,
    ) {
        invalidateListCache()
        if (kind == MediaKind.MANGA) return
        if (!isConnected) return
        val pinned = pinnedId?.toIntOrNull()
        val target = if (pinned != null) {
            SimklTarget("shows", linkedMapOf("simkl" to "$pinned"))
        } else {
            target(malId, tmdbId, tmdbIsTv, imdbId)
        } ?: return
        if (status != null) {
            addToList(target, status.simkl)
        }
        if (score != null) {
            post(
                "/sync/ratings",
                bodyFor(
                    target,
                    linkedMapOf("ids" to target.ids, "rating" to score.roundToInt().coerceIn(1, 10)),
                ),
            )
        }
        if (progress != null && progress > 0) {
            post(
                "/sync/history",
                bodyFor(
                    target,
                    linkedMapOf("ids" to target.ids, "episodes" to upTo(progress)),
                ),
            )
        }
    }

    override suspend fun searchEntries(
        query: String,
        kind: MediaKind,
    ): List<TrackerSearchResult> {
        if (kind == MediaKind.MANGA) return emptyList()
        if (query.trim().isEmpty()) return emptyList()
        val path = when (kind) {
            MediaKind.MOVIE -> "movie"
            MediaKind.TV -> "tv"
            else -> "anime"
        }
        return try {
            val req = authorizedRequest(
                "$API/search/$path?q=${URLEncoder.encode(query, "UTF-8")}&extended=full&limit=12",
            ).get().build()
            val list = executeJsonArray(req) ?: return emptyList()
            val out = ArrayList<TrackerSearchResult>(list.size)
            for (e in list) {
                val item = e as? Map<*, *> ?: continue
                val ids = (item["ids"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                val simkl = asInt(ids["simkl"] ?: ids["simkl_id"]) ?: continue
                val total = asInt(item["total_episodes"]) ?: asInt(item["episodes"])
                val year = asInt(item["year"])
                out.add(
                    TrackerSearchResult(
                        trackerName = displayName,
                        id = "$simkl",
                        title = "${item["title"] ?: "Unknown"}",
                        cover = posterUrl(item["poster"]),
                        subtitle = year?.let { "$it" },
                        maxEpisodes = if (total != null && total > 0) total else null,
                    ),
                )
            }
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override fun exportSession(): Map<String, Any?>? {
        if (!isConnected) return null
        return linkedMapOf(
            "accessToken" to box["accessToken"],
            "viewerName" to box["viewerName"],
            "viewerAvatar" to box["viewerAvatar"],
        )
    }

    override suspend fun importSession(session: Map<String, Any?>) {
        box.putAll(
            linkedMapOf(
                "accessToken" to session["accessToken"],
                "viewerName" to session["viewerName"],
                "viewerAvatar" to session["viewerAvatar"],
            ),
        )
        notifyListeners()
    }

    private suspend fun executeJsonObject(req: Request): Map<String, Any?>? = withContext(Dispatchers.IO) {
        try {
            client.newCall(req).execute().use { res ->
                if (res.code >= 500) return@use null
                val bodyStr = res.body?.string().orEmpty()
                if (bodyStr.isEmpty()) return@use null
                AniListApi.jsonObjectToMap(JSONObject(bodyStr))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun executeJsonArray(req: Request): List<Any?>? = withContext(Dispatchers.IO) {
        try {
            client.newCall(req).execute().use { res ->
                if (res.code >= 500) return@use null
                val bodyStr = res.body?.string().orEmpty()
                if (bodyStr.isEmpty()) return@use null
                val arr = JSONArray(bodyStr)
                List(arr.length()) { i -> jsonValueToKotlin(arr.opt(i)) }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val BOX_NAME = "simkl"
        const val LIST_CACHE_TTL_MS = 5 * 60_000L
        private const val TAG = "SimklService"
        private const val API = "https://api.simkl.com"
        private const val OAUTH_TIMEOUT_MS = 3 * 60_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        fun listCacheFresh(atMs: Long?, nowMs: Long): Boolean =
            atMs != null && (nowMs - atMs) in 0 until LIST_CACHE_TTL_MS

        fun playbackBody(
            malId: Int? = null,
            tmdbId: Int? = null,
            tmdbIsTv: Boolean = false,
            imdbId: String? = null,
            episode: Int? = null,
            season: Int? = null,
            seasonEpisode: Int? = null,
        ): Map<String, Any?>? {
            val ids = linkedMapOf<String, Any?>()
            if (malId != null && malId > 0) ids["mal"] = "$malId"
            if (tmdbId != null && tmdbId > 0) ids["tmdb"] = "$tmdbId"
            if (!imdbId.isNullOrEmpty()) ids["imdb"] = imdbId
            if (ids.isEmpty()) return null
            val anime = ids.containsKey("mal")
            val movie = !anime && !tmdbIsTv
            if (!movie && (episode == null || episode <= 0)) return null
            if (!anime && tmdbIsTv && ids.containsKey("tmdb")) ids["type"] = "tv"
            val seasoned = !anime && season != null && season > 0 && seasonEpisode != null && seasonEpisode > 0

            val body = linkedMapOf<String, Any?>()
            when {
                movie -> body["movie"] = linkedMapOf("ids" to ids)
                anime -> body["anime"] = linkedMapOf("ids" to ids)
                else -> body["show"] = linkedMapOf("ids" to ids)
            }
            if (!movie) {
                val epMap = linkedMapOf<String, Any?>()
                if (seasoned) epMap["season"] = season
                epMap["number"] = if (seasoned) seasonEpisode else episode
                body["episode"] = epMap
            }
            return body
        }

        fun watchedBody(
            episode: Int,
            season: Int?,
            seasonEpisode: Int?,
            malId: Int?,
        ): Map<String, Any?> {
            if (season == null || season <= 0 || seasonEpisode == null || seasonEpisode <= 0 || malId != null) {
                return mapOf("episodes" to upTo(episode))
            }
            return mapOf(
                "seasons" to listOf(
                    mapOf("number" to season, "episodes" to upTo(seasonEpisode)),
                ),
            )
        }

        private fun upTo(n: Int): List<Map<String, Any?>> =
            (1..n).map { mapOf("number" to it) }

        private fun posterUrl(poster: Any?): String? {
            if (poster !is String || poster.isEmpty()) return null
            if (poster.startsWith("http")) return poster
            return "https://simkl.in/posters/${poster}_m.jpg"
        }

        private fun statusFromSimkl(status: String?): WatchStatus? = when (status) {
            "watching" -> WatchStatus.WATCHING
            "plantowatch" -> WatchStatus.PLANNING
            "completed" -> WatchStatus.COMPLETED
            "hold" -> WatchStatus.PAUSED
            "dropped", "notinteresting" -> WatchStatus.DROPPED
            else -> null
        }

        private fun asInt(v: Any?): Int? = when (v) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull()
            else -> null
        }

        private fun asDouble(v: Any?): Double? = when (v) {
            is Number -> v.toDouble()
            is String -> v.toDoubleOrNull()
            else -> null
        }

        private fun toJsonObject(map: Map<String, Any?>): JSONObject {
            val obj = JSONObject()
            for ((k, v) in map) obj.put(k, toJsonValue(v))
            return obj
        }

        private fun toJsonValue(v: Any?): Any = when (v) {
            null -> JSONObject.NULL
            is Map<*, *> -> {
                val obj = JSONObject()
                for ((mk, mv) in v) {
                    if (mk != null) obj.put(mk.toString(), toJsonValue(mv))
                }
                obj
            }
            is Iterable<*> -> {
                val arr = JSONArray()
                for (item in v) arr.put(toJsonValue(item))
                arr
            }
            else -> v
        }

        private fun jsonValueToKotlin(v: Any?): Any? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> AniListApi.jsonObjectToMap(v)
            is JSONArray -> List(v.length()) { i -> jsonValueToKotlin(v.opt(i)) }
            else -> v
        }
    }
}
