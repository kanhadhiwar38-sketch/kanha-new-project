/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/mal_service.dart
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
import com.example.core.models.malStatusFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** MAL's list-endpoint root for [kind] (`anime` or `manga`). */
fun malRoot(kind: MediaKind): String = if (kind == MediaKind.MANGA) "manga" else "anime"

/** MAL's total-count field for [kind]. */
fun malTotalField(kind: MediaKind): String =
    if (kind == MediaKind.MANGA) "num_chapters" else "num_episodes"

/** MAL's `my_list_status` progress WRITE field for [kind] (PATCH body key). */
fun malProgressField(kind: MediaKind): String =
    if (kind == MediaKind.MANGA) "num_chapters_read" else "num_watched_episodes"

/** MAL's `my_list_status` progress READ field for [kind] (GET response key). */
fun malProgressReadField(kind: MediaKind): String =
    if (kind == MediaKind.MANGA) "num_chapters_read" else "num_episodes_watched"

fun malSearchPath(kind: MediaKind, title: String): String =
    "${malRoot(kind)}?q=${URLEncoder.encode(title, "UTF-8")}&limit=1&fields=${malTotalField(kind)}"

fun malTotalPath(kind: MediaKind, id: Int): String =
    "${malRoot(kind)}/$id?fields=${malTotalField(kind)}"

fun malEntryPath(kind: MediaKind, id: Int): String =
    "${malRoot(kind)}/$id?fields=${malTotalField(kind)},my_list_status"

fun malSearchEntriesPath(kind: MediaKind, query: String): String =
    "${malRoot(kind)}?q=${URLEncoder.encode(query, "UTF-8")}&limit=12" +
        "&fields=${malTotalField(kind)},media_type,start_season,main_picture"

fun malListStatusPath(kind: MediaKind, id: Int): String =
    "${malRoot(kind)}/$id/my_list_status"

fun malUserListPath(kind: MediaKind): String =
    "users/@me/${malRoot(kind)}list" +
        "?fields=list_status,${malTotalField(kind)},main_picture" +
        "${if (kind == MediaKind.MANGA) ",media_type" else ""}&limit=1000&nsfw=true"

fun malWatchStatus(status: String?): WatchStatus? = when (status) {
    "watching", "reading" -> WatchStatus.WATCHING
    "plan_to_watch", "plan_to_read" -> WatchStatus.PLANNING
    "completed" -> WatchStatus.COMPLETED
    "on_hold" -> WatchStatus.PAUSED
    "dropped" -> WatchStatus.DROPPED
    else -> null
}

fun malProviderType(kind: MediaKind, mediaType: String?): ProviderType {
    if (kind != MediaKind.MANGA) return ProviderType.ANIME
    return if (mediaType == "novel" || mediaType == "light_novel") {
        ProviderType.NOVEL
    } else {
        ProviderType.MANGA
    }
}

internal fun parseIsoDateToEpochMs(raw: String?): Long? {
    val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val normalized = s.replace(' ', 'T')
    val patterns = arrayOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd",
    )
    for (p in patterns) {
        try {
            val fmt = SimpleDateFormat(p, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val parsed = fmt.parse(normalized)
            if (parsed != null) return parsed.time
        } catch (_: Throwable) {
        }
    }
    return null
}

/**
 * Parse ONE page of a MAL user-list response into library stubs.
 * Progress is read with [malProgressReadField] (`num_episodes_watched` on anime).
 */
fun parseMalListPage(body: Any?, kind: MediaKind): List<TrackerListItem> {
    val map = body as? Map<*, *> ?: return emptyList()
    val data = map["data"] as? List<*> ?: return emptyList()
    val progressField = malProgressReadField(kind)
    val out = ArrayList<TrackerListItem>(data.size)
    for (e in data) {
        val entry = e as? Map<*, *> ?: continue
        val node = entry["node"] as? Map<*, *> ?: continue
        val ls = entry["list_status"] as? Map<*, *> ?: continue
        val id = (node["id"] as? Number)?.toInt() ?: continue
        val status = malWatchStatus(ls["status"] as? String) ?: continue
        val pic = node["main_picture"] as? Map<*, *>
        val cover = (pic?.get("large") as? String) ?: (pic?.get("medium") as? String)
        val rawScore = (ls["score"] as? Number)?.toDouble()
        val updatedAtMs = parseIsoDateToEpochMs(ls["updated_at"] as? String)
        out.add(
            TrackerListItem(
                updatedAtMs = updatedAtMs,
                item = MediaItem(
                    id = if (kind == MediaKind.MANGA) {
                        "tracker:mal:manga:$id"
                    } else {
                        "tracker:mal:$id"
                    },
                    title = "${node["title"] ?: ""}",
                    cover = cover,
                    type = malProviderType(kind, node["media_type"] as? String),
                    malId = id,
                    url = "",
                    sourceId = "",
                ),
                status = status,
                progress = (ls[progressField] as? Number)?.toInt(),
                score = if (rawScore != null && rawScore > 0.0) rawScore else null,
                totalEpisodes = (node[malTotalField(kind)] as? Number)?.toInt(),
            ),
        )
    }
    return out
}

/**
 * MyAnimeList tracker. OAuth2 with PKCE (plain method, no client secret).
 */
class MalService(
    private val client: OkHttpClient,
    private val isTv: Boolean = false,
) : BaseTrackerListenable(), Tracker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var linkJob: Job? = null
    @Volatile
    private var pending: CompletableDeferred<Boolean>? = null

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    init {
        if (!isTv) {
            linkJob = scope.launch {
                TrackerDeepLinkBus.links.collect { uri -> onLink(uri) }
            }
            TrackerDeepLinkBus.initialUri?.let { uri ->
                if (uri.scheme == TrackerOAuthConfig.REDIRECT_SCHEME &&
                    uri.host == TrackerOAuthConfig.MAL_REDIRECT_HOST
                ) {
                    TrackerDeepLinkBus.consumeInitialUri()
                    scope.launch { onLink(uri) }
                }
            }
        }
    }

    override val displayName: String = "MyAnimeList"
    override val supportsReading: Boolean = true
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

    // ── OAuth (PKCE) ───────────────────────────────────────────────────────────

    private fun randomString(len: Int): String {
        val sb = StringBuilder(len)
        repeat(len) {
            sb.append(PKCE_CHARS[secureRandom.nextInt(PKCE_CHARS.length)])
        }
        return sb.toString()
    }

    override suspend fun connect(): Boolean {
        val clientId = TrackerOAuthConfig.malClientId
        if (clientId.isEmpty()) {
            Log.w(TAG, "MAL_CLIENT_ID is not configured")
            return false
        }
        val verifier = randomString(96)
        val state = randomString(16)
        box.put("codeVerifier", verifier)
        box.put("state", state)
        val url =
            "$AUTH_BASE/authorize?response_type=code" +
                "&client_id=$clientId" +
                "&code_challenge=$verifier&code_challenge_method=plain" +
                "&state=$state" +
                "&redirect_uri=${URLEncoder.encode(TrackerOAuthConfig.MAL_REDIRECT_URI, "UTF-8")}"
        val deferred = CompletableDeferred<Boolean>()
        pending = deferred
        val launched = TrackerPlatformHooks.launchExternalUrl(url)
        if (!launched) {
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
            uri.host != TrackerOAuthConfig.MAL_REDIRECT_HOST
        ) {
            return
        }
        handleRedirect(uri)
    }

    private suspend fun handleRedirect(uri: Uri) {
        val code = uri.getQueryParameter("code")
        if (code.isNullOrEmpty()) {
            resolvePending(false)
            return
        }
        val verifier = box["codeVerifier"] as? String
        val clientId = TrackerOAuthConfig.malClientId
        if (verifier == null || clientId.isEmpty()) {
            resolvePending(false)
            return
        }
        try {
            val form = FormBody.Builder()
                .add("client_id", clientId)
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("code_verifier", verifier)
                .add("redirect_uri", TrackerOAuthConfig.MAL_REDIRECT_URI)
                .build()
            val body = executeJson(Request.Builder().url("$AUTH_BASE/token").post(form).build())
            val ok = storeToken(body)
            if (!ok) {
                resolvePending(false)
                return
            }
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
        if (p != null && !p.isCompleted) {
            p.complete(ok)
        }
    }

    private fun storeToken(data: Any?): Boolean {
        val map = data as? Map<*, *> ?: return false
        val access = map["access_token"] as? String
        if (access.isNullOrEmpty()) return false
        val expiresIn = (map["expires_in"] as? Number)?.toLong() ?: 2592000L
        box.put("accessToken", access)
        val refresh = map["refresh_token"] as? String
        if (refresh != null) box.put("refreshToken", refresh)
        box.put("expiresAt", System.currentTimeMillis() + expiresIn * 1000L)
        return true
    }

    private suspend fun validToken(): String? {
        val token = box["accessToken"] as? String
        if (token.isNullOrEmpty()) return null
        val expiresAt = (box["expiresAt"] as? Number)?.toLong() ?: 0L
        if (System.currentTimeMillis() < expiresAt - 60_000L) return token

        val refresh = box["refreshToken"] as? String ?: return token
        val clientId = TrackerOAuthConfig.malClientId
        if (clientId.isEmpty()) return token
        try {
            val form = FormBody.Builder()
                .add("client_id", clientId)
                .add("grant_type", "refresh_token")
                .add("refresh_token", refresh)
                .build()
            val body = executeJson(Request.Builder().url("$AUTH_BASE/token").post(form).build())
            if (storeToken(body)) {
                return box["accessToken"] as? String
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
        return null
    }

    private suspend fun fetchViewer() {
        val token = box["accessToken"] as? String ?: return
        try {
            val req = Request.Builder()
                .url("$API/users/@me?fields=name,picture")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val d = executeJson(req) as? Map<*, *> ?: return
            if (d["name"] != null) {
                box.put("viewerName", "${d["name"]}")
                val pic = d["picture"] as? String
                if (pic != null) box.put("viewerAvatar", pic)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    override suspend fun disconnect() {
        box.deleteAll(listOf("accessToken", "refreshToken", "expiresAt", "viewerName", "viewerAvatar"))
        notifyListeners()
    }

    // ── Anime / Manga resolution (kind-namespaced caches) ──────────────────────

    private suspend fun resolveAnime(malId: Int?, title: String?): MalMatch? {
        val token = validToken() ?: return null
        if (malId != null) {
            return MalMatch(id = malId, total = totalEpisodes(malId, token))
        }
        if (title.isNullOrBlank()) return null
        val key = title.trim().lowercase()
        val cached = (box["title2mal"] as? Map<*, *>)?.get(key) as? Number
        if (cached != null) {
            val id = cached.toInt()
            return MalMatch(id = id, total = totalEpisodes(id, token))
        }
        return try {
            val req = Request.Builder()
                .url("$API/anime?q=${URLEncoder.encode(title, "UTF-8")}&limit=1&fields=num_episodes")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val d = executeJson(req) as? Map<*, *> ?: return null
            val list = d["data"] as? List<*>
            val first = list?.firstOrNull() as? Map<*, *>
            val node = first?.get("node") as? Map<*, *>
            val id = (node?.get("id") as? Number)?.toInt() ?: return null
            val m = copyStringMap(box["title2mal"])
            m[key] = id
            box.put("title2mal", m)
            val total = (node["num_episodes"] as? Number)?.toInt()
            if (total != null && total > 0) cacheEps(id, total)
            MalMatch(id = id, total = total)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun totalEpisodes(id: Int, token: String): Int? {
        val cached = ((box["eps"] as? Map<*, *>)?.get("$id") as? Number)?.toInt()
        if (cached != null) return cached
        return try {
            val req = Request.Builder()
                .url("$API/anime/$id?fields=num_episodes")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val d = executeJson(req) as? Map<*, *>
            val n = (d?.get("num_episodes") as? Number)?.toInt()
            if (n != null && n > 0) cacheEps(id, n)
            if (n != null && n > 0) n else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun cacheEps(id: Int, total: Int) {
        val m = copyStringMap(box["eps"])
        m["$id"] = total
        box.put("eps", m)
    }

    private suspend fun resolveManga(malId: Int?, title: String?): MalMatch? {
        val token = validToken() ?: return null
        if (malId != null) {
            return MalMatch(id = malId, total = totalChapters(malId, token))
        }
        if (title.isNullOrBlank()) return null
        val key = title.trim().lowercase()
        val cached = (box["title2mal_manga"] as? Map<*, *>)?.get(key) as? Number
        if (cached != null) {
            val id = cached.toInt()
            return MalMatch(id = id, total = totalChapters(id, token))
        }
        return try {
            val req = Request.Builder()
                .url("$API/${malSearchPath(MediaKind.MANGA, title)}")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val d = executeJson(req) as? Map<*, *> ?: return null
            val list = d["data"] as? List<*>
            val first = list?.firstOrNull() as? Map<*, *>
            val node = first?.get("node") as? Map<*, *>
            val id = (node?.get("id") as? Number)?.toInt() ?: return null
            val m = copyStringMap(box["title2mal_manga"])
            m[key] = id
            box.put("title2mal_manga", m)
            val total = (node["num_chapters"] as? Number)?.toInt()
            if (total != null && total > 0) cacheChapters(id, total)
            MalMatch(id = id, total = total)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun totalChapters(id: Int, token: String): Int? {
        val cached = ((box["eps_manga"] as? Map<*, *>)?.get("$id") as? Number)?.toInt()
        if (cached != null) return cached
        return try {
            val req = Request.Builder()
                .url("$API/${malTotalPath(MediaKind.MANGA, id)}")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val d = executeJson(req) as? Map<*, *>
            val n = (d?.get("num_chapters") as? Number)?.toInt()
            if (n != null && n > 0) cacheChapters(id, n)
            if (n != null && n > 0) n else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun cacheChapters(id: Int, total: Int) {
        val m = copyStringMap(box["eps_manga"])
        m["$id"] = total
        box.put("eps_manga", m)
    }

    private suspend fun resolveFor(kind: MediaKind, malId: Int?, title: String?): MalMatch? =
        if (kind == MediaKind.MANGA) resolveManga(malId, title) else resolveAnime(malId, title)

    // ── Scrobble high-water mark & writes ──────────────────────────────────────

    private fun scrobbled(id: Int, kind: MediaKind): Int {
        val key = if (kind == MediaKind.MANGA) "scrobbled_manga" else "scrobbled"
        return ((box[key] as? Map<*, *>)?.get("$id") as? Number)?.toInt() ?: 0
    }

    private fun setScrobbled(id: Int, kind: MediaKind, progress: Int) {
        val key = if (kind == MediaKind.MANGA) "scrobbled_manga" else "scrobbled"
        val m = copyStringMap(box[key])
        m["$id"] = progress
        box.put(key, m)
    }

    private suspend fun patch(id: Int, kind: MediaKind, fields: Map<String, String>): Boolean {
        val token = validToken() ?: return false
        val formBuilder = FormBody.Builder()
        for ((k, v) in fields) {
            formBuilder.add(k, v)
        }
        val req = Request.Builder()
            .url("$API/${malListStatusPath(kind, id)}")
            .header("Authorization", "Bearer $token")
            .patch(formBuilder.build())
            .build()
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(req).execute().use { res ->
                    res.code in 200..299
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                false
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
        if (!isConnected || !autoSync) return
        val a = resolveFor(kind, malId, title) ?: return
        val total = a.total
        if (total != null && total > 0 && scrobbled(a.id, kind) >= total) return
        patch(
            a.id,
            kind,
            mapOf("status" to malStatusFor(WatchStatus.WATCHING, reading = kind == MediaKind.MANGA)),
        )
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
        if (!isConnected || !autoSync || episode <= 0) return
        val a = resolveFor(kind, malId, title) ?: return
        if (episode <= scrobbled(a.id, kind)) return
        var ep = episode
        val total = a.total
        if (total != null && total > 0 && ep > total) ep = total
        val status = if (total != null && total > 0 && ep >= total) {
            "completed"
        } else {
            malStatusFor(WatchStatus.WATCHING, reading = kind == MediaKind.MANGA)
        }
        val ok = patch(
            a.id,
            kind,
            mapOf(
                "status" to status,
                malProgressField(kind) to "$ep",
            ),
        )
        if (ok) setScrobbled(a.id, kind, ep)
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
        if (!isConnected) return
        val a = resolveFor(kind, malId, title) ?: return
        val fields = LinkedHashMap<String, String>()
        fields["status"] = malStatusFor(status, reading = kind == MediaKind.MANGA)
        val total = a.total
        if (status == WatchStatus.COMPLETED && total != null && total > 0) {
            fields[malProgressField(kind)] = "$total"
        }
        val ok = patch(a.id, kind, fields)
        if (ok && status == WatchStatus.COMPLETED && total != null && total > 0) {
            setScrobbled(a.id, kind, total)
        }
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
        if (!isConnected) return
        val id = pinnedId?.toIntOrNull() ?: resolveFor(kind, malId, title)?.id ?: return
        val token = validToken() ?: return
        val req = Request.Builder()
            .url("$API/${malListStatusPath(kind, id)}")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        withContext(Dispatchers.IO) {
            try {
                client.newCall(req).execute().use { }
                setScrobbled(id, kind, 0)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    // ── Tracker reads ──────────────────────────────────────────────────────────

    override suspend fun fetchList(): List<TrackerListItem> {
        if (!isConnected) return emptyList()
        val token = validToken() ?: return emptyList()
        return coroutineScope {
            val anime = async { fetchListOf(MediaKind.ANIME, token) }
            val manga = async { fetchListOf(MediaKind.MANGA, token) }
            anime.await() + manga.await()
        }
    }

    private suspend fun fetchListOf(kind: MediaKind, token: String): List<TrackerListItem> {
        return try {
            val items = ArrayList<TrackerListItem>()
            var url = "$API/${malUserListPath(kind)}"
            for (page in 0 until 5) {
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
                val body = executeJson(req) as? Map<*, *> ?: break
                items.addAll(parseMalListPage(body, kind))
                val paging = body["paging"] as? Map<*, *>
                val next = paging?.get("next") as? String
                if (next.isNullOrEmpty()) break
                url = next
            }
            items
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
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
        if (!isConnected) return null
        val token = validToken() ?: return null
        val id = pinnedId?.toIntOrNull() ?: resolveFor(kind, malId, title)?.id ?: return null
        return try {
            val req = Request.Builder()
                .url("$API/${malEntryPath(kind, id)}")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val d = executeJson(req) as? Map<*, *> ?: return null
            val ls = d["my_list_status"] as? Map<*, *>
            val total = (d[malTotalField(kind)] as? Number)?.toInt()
            val rawScore = (ls?.get("score") as? Number)?.toDouble()
            val reading = kind == MediaKind.MANGA
            val totalOrNull = if (total != null && total > 0) total else null
            TrackerEntry(
                trackerName = displayName,
                onList = ls != null,
                url = "https://myanimelist.net/${if (reading) "manga" else "anime"}/$id",
                title = (d["title"] as? String)?.trim(),
                status = malWatchStatus(ls?.get("status") as? String),
                score = if (rawScore == null || rawScore == 0.0) null else rawScore,
                progress = (ls?.get(malProgressReadField(kind)) as? Number)?.toInt(),
                maxEpisodes = if (reading) null else totalOrNull,
                chapters = if (reading) totalOrNull else null,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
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
        if (!isConnected) return
        val id = pinnedId?.toIntOrNull() ?: resolveFor(kind, malId, title)?.id ?: return
        val fields = LinkedHashMap<String, String>()
        if (status != null) {
            fields["status"] = malStatusFor(status, reading = kind == MediaKind.MANGA)
        }
        if (progress != null) fields[malProgressField(kind)] = "$progress"
        if (score != null) fields["score"] = "${score.roundToInt().coerceIn(0, 10)}"
        if (fields.isEmpty()) return
        val ok = patch(id, kind, fields)
        if (ok && progress != null) setScrobbled(id, kind, progress)
    }

    override suspend fun searchEntries(
        query: String,
        kind: MediaKind,
    ): List<TrackerSearchResult> {
        if (kind == MediaKind.MOVIE || kind == MediaKind.TV) return emptyList()
        if (query.trim().isEmpty()) return emptyList()
        val token = validToken() ?: return emptyList()
        return try {
            val req = Request.Builder()
                .url("$API/${malSearchEntriesPath(kind, query)}")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val d = executeJson(req) as? Map<*, *> ?: return emptyList()
            val list = d["data"] as? List<*> ?: return emptyList()
            val out = ArrayList<TrackerSearchResult>(list.size)
            for (e in list) {
                val entry = e as? Map<*, *> ?: continue
                val node = entry["node"] as? Map<*, *> ?: continue
                val id = (node["id"] as? Number)?.toInt() ?: continue
                val pic = node["main_picture"] as? Map<*, *>
                val total = (node[malTotalField(kind)] as? Number)?.toInt()
                out.add(
                    TrackerSearchResult(
                        trackerName = displayName,
                        id = "$id",
                        title = "${node["title"] ?: "Unknown"}",
                        cover = (pic?.get("medium") as? String) ?: (pic?.get("large") as? String),
                        subtitle = searchSubtitle(node),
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
            "refreshToken" to box["refreshToken"],
            "expiresAt" to (box["expiresAt"] as? Number)?.toLong(),
            "viewerName" to box["viewerName"],
            "viewerAvatar" to box["viewerAvatar"],
        )
    }

    override suspend fun importSession(session: Map<String, Any?>) {
        box.putAll(
            linkedMapOf(
                "accessToken" to session["accessToken"],
                "refreshToken" to session["refreshToken"],
                "expiresAt" to session["expiresAt"],
                "viewerName" to session["viewerName"],
                "viewerAvatar" to session["viewerAvatar"],
            ),
        )
        notifyListeners()
    }

    fun dispose() {
        linkJob?.cancel()
        linkJob = null
    }

    private suspend fun executeJson(req: Request): Map<String, Any?>? = withContext(Dispatchers.IO) {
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

    private data class MalMatch(val id: Int, val total: Int?)

    companion object {
        const val BOX_NAME = "mal"
        private const val TAG = "MalService"
        private const val AUTH_BASE = "https://myanimelist.net/v1/oauth2"
        private const val API = "https://api.myanimelist.net/v2"
        private const val OAUTH_TIMEOUT_MS = 3 * 60_000L
        private const val PKCE_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        private val secureRandom = SecureRandom()

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        private fun copyStringMap(raw: Any?): LinkedHashMap<String, Any?> {
            val m = raw as? Map<*, *> ?: return LinkedHashMap()
            val out = LinkedHashMap<String, Any?>(m.size)
            for ((k, v) in m) {
                if (k is String) out[k] = v
            }
            return out
        }

        private fun searchSubtitle(node: Map<*, *>): String? {
            val type = (node["media_type"] as? String)?.uppercase()
            val year = ((node["start_season"] as? Map<*, *>)?.get("year") as? Number)?.toInt()
            val parts = buildList {
                if (!type.isNullOrEmpty()) add(type)
                if (year != null) add("$year")
            }
            return if (parts.isEmpty()) null else parts.joinToString(" · ")
        }
    }
}
