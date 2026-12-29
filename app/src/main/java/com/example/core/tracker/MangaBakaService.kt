/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/mangabaka_service.dart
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.roundToInt

/**
 * MangaBaka tracker — manga, manhwa, manhua AND novels (reading-only).
 * OAuth 2.0 authorization-code with S256 PKCE and no client secret.
 */
class MangaBakaService(
    private val client: OkHttpClient,
    private val isTv: Boolean = false,
) : BaseTrackerListenable(), Tracker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var linkJob: Job? = null
    @Volatile
    private var pending: CompletableDeferred<Boolean>? = null
    @Volatile
    private var verifier: String? = null
    private val seriesCache = LinkedHashMap<Int, Map<String, Any?>>()

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    init {
        if (!isTv) {
            linkJob = scope.launch {
                TrackerDeepLinkBus.links.collect { uri -> onLink(uri) }
            }
            TrackerDeepLinkBus.initialUri?.let { uri ->
                if (uri.scheme == TrackerOAuthConfig.REDIRECT_SCHEME &&
                    uri.host == TrackerOAuthConfig.MANGABAKA_REDIRECT_HOST
                ) {
                    TrackerDeepLinkBus.consumeInitialUri()
                    scope.launch { onLink(uri) }
                }
            }
        }
    }

    override val displayName: String = "MangaBaka"
    override val supportsReading: Boolean = true
    override val isConnected: Boolean
        get() = !(box["accessToken"] as? String).isNullOrEmpty()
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

    // ── Connect / Disconnect ───────────────────────────────────────────────────

    override suspend fun connect(): Boolean {
        val clientId = TrackerOAuthConfig.mangabakaClientId
        if (clientId.isEmpty()) {
            Log.w(TAG, "MANGABAKA_CLIENT_ID is not configured")
            return false
        }
        val ver = newVerifier()
        verifier = ver
        val authUrl =
            "${TrackerOAuthConfig.MANGABAKA_AUTHORIZE_URL}?response_type=code" +
                "&client_id=$clientId" +
                "&redirect_uri=${URLEncoder.encode(TrackerOAuthConfig.MANGABAKA_REDIRECT_URI, "UTF-8")}" +
                "&scope=${URLEncoder.encode(TrackerOAuthConfig.MANGABAKA_SCOPES, "UTF-8")}" +
                "&code_challenge=${challengeFor(ver)}" +
                "&code_challenge_method=S256"
        val deferred = CompletableDeferred<Boolean>()
        pending = deferred
        val ok = TrackerPlatformHooks.launchExternalUrl(authUrl)
        if (!ok) {
            pending = null
            verifier = null
            return false
        }
        return try {
            withTimeoutOrNull(OAUTH_TIMEOUT_MS) { deferred.await() } ?: false
        } finally {
            if (pending === deferred) pending = null
            verifier = null
        }
    }

    internal suspend fun onLink(uri: Uri) {
        if (uri.scheme != TrackerOAuthConfig.REDIRECT_SCHEME ||
            uri.host != TrackerOAuthConfig.MANGABAKA_REDIRECT_HOST
        ) {
            return
        }
        handleRedirect(uri)
    }

    private suspend fun handleRedirect(uri: Uri) {
        val code = uri.getQueryParameter("code")
        val ver = verifier
        verifier = null
        val clientId = TrackerOAuthConfig.mangabakaClientId
        if (code.isNullOrEmpty() || ver == null || clientId.isEmpty()) {
            resolvePending(false)
            return
        }
        try {
            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("client_id", clientId)
                .add("redirect_uri", TrackerOAuthConfig.MANGABAKA_REDIRECT_URI)
                .add("code_verifier", ver)
                .build()
            val body = executeJson(
                Request.Builder().url(TrackerOAuthConfig.MANGABAKA_TOKEN_URL).post(form).build(),
            )?.data
            val stored = storeTokens(body)
            nameFromIdToken(body)
            fetchUserInfo()
            if (!stored) {
                resolvePending(false)
                return
            }
            fetchViewer()
            notifyListeners()
            resolvePending(true)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            resolvePending(false)
        }
    }

    private fun storeTokens(data: Any?): Boolean {
        val map = data as? Map<*, *> ?: return false
        val token = map["access_token"] as? String
        if (token.isNullOrEmpty()) return false
        box.put("accessToken", token)
        val refresh = map["refresh_token"] as? String
        if (!refresh.isNullOrEmpty()) box.put("refreshToken", refresh)
        val expiresIn = (map["expires_in"] as? Number)?.toLong()
        if (expiresIn != null) {
            box.put("expiresAt", System.currentTimeMillis() + expiresIn * 1000L)
        }
        return true
    }

    private fun nameFromIdToken(tokenBody: Any?) {
        val body = tokenBody as? Map<*, *> ?: return
        val idToken = body["id_token"] as? String ?: return
        try {
            val parts = idToken.split('.')
            if (parts.size != 3) return
            val b64 = parts[1].replace('-', '+').replace('_', '/')
            val rem = b64.length % 4
            val padded = if (rem == 0) b64 else b64 + "=".repeat(4 - rem)
            val decoded = padded.decodeBase64()?.utf8() ?: return
            val claims = AniListApi.jsonObjectToMap(JSONObject(decoded))
            val name = claims["name"] ?: claims["preferred_username"]
            if (name is String && name.isNotEmpty()) {
                box.put("viewerName", name)
            }
        } catch (_: Throwable) {
            // Cosmetic only.
        }
    }

    private fun resolvePending(ok: Boolean) {
        val p = pending
        pending = null
        if (p != null && !p.isCompleted) {
            p.complete(ok)
        }
    }

    private suspend fun fetchUserInfo() {
        try {
            val req = Request.Builder()
                .url("https://mangabaka.org/auth/oauth2/userinfo")
                .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
                .header("Accept", "application/json")
                .get()
                .build()
            val d = executeJson(req)?.data as? Map<*, *> ?: return
            val name = d["name"] ?: d["preferred_username"] ?: d["given_name"]
            if (name is String && name.isNotEmpty()) {
                box.put("viewerName", name)
            }
            val pic = d["picture"] as? String
            if (!pic.isNullOrEmpty()) {
                box.put("viewerAvatar", pic)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    private suspend fun fetchViewer() {
        try {
            val req = Request.Builder()
                .url("${TrackerOAuthConfig.MANGABAKA_API}/v1/my/profile")
                .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
                .header("Accept", "application/json")
                .get()
                .build()
            val d = executeJson(req)?.data as? Map<*, *>
            val user = (d?.get("data") as? Map<*, *>) ?: d
            if (user != null) {
                for (k in listOf("nickname", "preferred_username", "username")) {
                    val v = user[k] as? String
                    if (!v.isNullOrEmpty()) {
                        box.put("viewerName", v)
                        break
                    }
                }
            }
            if (viewerName.isNullOrEmpty()) {
                box.put("viewerName", "MangaBaka account")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    override suspend fun disconnect() {
        val token = box["accessToken"] as? String
        box.deleteAll(listOf("accessToken", "refreshToken", "expiresAt", "viewerName", "viewerAvatar"))
        notifyListeners()
        val clientId = TrackerOAuthConfig.mangabakaClientId
        if (!token.isNullOrEmpty() && clientId.isNotEmpty()) {
            try {
                val form = FormBody.Builder()
                    .add("token", token)
                    .add("client_id", clientId)
                    .build()
                executeJson(
                    Request.Builder().url(TrackerOAuthConfig.MANGABAKA_REVOKE_URL).post(form).build(),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    // ── Reads ──────────────────────────────────────────────────────────────────

    override suspend fun fetchList(): List<TrackerListItem> {
        if (!isConnected) return emptyList()
        return try {
            val req = Request.Builder()
                .url("${TrackerOAuthConfig.MANGABAKA_API}/v1/my/library")
                .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
                .header("Accept", "application/json")
                .get()
                .build()
            val res = executeJson(req) ?: return emptyList()
            if (res.code == 401) {
                onUnauthorized()
                return emptyList()
            }
            val d = res.data as? Map<*, *> ?: return emptyList()
            val rows = d["data"] as? List<*> ?: return emptyList()
            rows.mapNotNull { itemFrom(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun itemFrom(raw: Any?): TrackerListItem? {
        val map = raw as? Map<*, *> ?: return null
        val series = (map["Series"] as? Map<*, *>) ?: (map["series"] as? Map<*, *>) ?: return null
        val id = series["id"] ?: map["series_id"] ?: return null
        val title = "${series["title"] ?: ""}"
        if (title.isEmpty()) return null
        val progress = (map["progress_chapter"] as? Number)?.toDouble()?.roundToInt()
        val rating = map["rating"] as? Number
        val total = (series["total_chapters"] as? Number)?.toInt()
        return TrackerListItem(
            item = MediaItem(
                id = "tracker:mangabaka:manga:$id",
                title = title,
                url = "",
                sourceId = "",
                type = if ("${series["type"]}".equals("novel", ignoreCase = true)) {
                    ProviderType.NOVEL
                } else {
                    ProviderType.MANGA
                },
                cover = coverUrl(series["cover"]),
                malId = sourceId(series, "my_anime_list"),
                anilistId = sourceId(series, "anilist"),
            ),
            status = statusFrom(map["state"]),
            progress = progress,
            score = rating?.let { ratingIn(it.toDouble()) },
            totalEpisodes = total,
            updatedAtMs = parseIsoDateToEpochMs("${map["start_date"] ?: ""}"),
        )
    }

    private fun onUnauthorized() {
        box.delete("accessToken")
        notifyListeners()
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
        if (!isConnected || kind != MediaKind.MANGA) return null
        val id = seriesIdFor(malId = malId, title = title, pinnedId = pinnedId, novel = novel)
            ?: return null
        return try {
            val req = Request.Builder()
                .url("${TrackerOAuthConfig.MANGABAKA_API}/v1/my/library/$id")
                .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
                .header("Accept", "application/json")
                .get()
                .build()
            val d = executeJson(req)?.data as? Map<*, *> ?: return null
            val row = d["data"] as? Map<*, *> ?: return null
            val series = (row["Series"] as? Map<*, *>) ?: series(id)
            val seriesTitle = "${series?.get("title") ?: ""}"
            if (seriesTitle.isEmpty()) {
                Log.d(TAG, "[mb] entry $id still has no title; keys=${row.keys}")
            }
            val progress = (row["progress_chapter"] as? Number)?.toDouble()?.roundToInt()
            val rating = row["rating"] as? Number
            TrackerEntry(
                trackerName = displayName,
                onList = true,
                title = seriesTitle,
                status = statusFrom(row["state"]),
                progress = progress,
                score = rating?.let { ratingIn(it.toDouble()) },
                chapters = (series?.get("total_chapters") as? Number)?.toInt(),
                url = "${series?.get("canonical_url") ?: ""}",
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun series(id: Int): Map<String, Any?>? {
        synchronized(seriesCache) { seriesCache[id] }?.let { return it }
        return try {
            val req = Request.Builder()
                .url("${TrackerOAuthConfig.MANGABAKA_API}/v1/series/$id")
                .get()
                .build()
            val r = executeJson(req)?.data as? Map<*, *> ?: return null
            val d = r["data"] as? Map<*, *> ?: return null
            val out = LinkedHashMap<String, Any?>(d.size)
            for ((k, v) in d) {
                if (k is String) out[k] = v
            }
            synchronized(seriesCache) { seriesCache[id] = out }
            out
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    // ── Resolution & writes ────────────────────────────────────────────────────

    private suspend fun seriesIdFor(
        malId: Int? = null,
        title: String? = null,
        pinnedId: String? = null,
        novel: Boolean = false,
    ): Int? {
        val pinned = pinnedId?.toIntOrNull()
        if (pinned != null) return pinned
        val q = title?.trim().orEmpty()
        if (q.isEmpty()) return null
        return try {
            val url = "${TrackerOAuthConfig.MANGABAKA_API}/v1/series/search"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("q", q)
                .build()
            val res = executeJson(Request.Builder().url(url).get().build())?.data as? Map<*, *>
            val rows = res?.get("data") as? List<*> ?: return null
            if (rows.isEmpty()) return null
            if (malId != null) {
                for (r in rows) {
                    val rm = r as? Map<*, *> ?: continue
                    if (sourceId(rm, "my_anime_list") == malId) {
                        return (rm["id"] as? Number)?.toInt() ?: "${rm["id"]}".toIntOrNull()
                    }
                }
                return null
            }
            if (novel) {
                for (r in rows) {
                    val rm = r as? Map<*, *> ?: continue
                    if ("${rm["type"]}".equals("novel", ignoreCase = true)) {
                        return (rm["id"] as? Number)?.toInt() ?: "${rm["id"]}".toIntOrNull()
                    }
                }
            }
            val first = rows.first() as? Map<*, *> ?: return null
            (first["id"] as? Number)?.toInt() ?: "${first["id"]}".toIntOrNull()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun patch(seriesId: Int, body: Map<String, Any?>) {
        if (body.isEmpty() || !isConnected) return
        try {
            val json = JSONObject(body).toString()
            val req = Request.Builder()
                .url("${TrackerOAuthConfig.MANGABAKA_API}/v1/my/library/$seriesId")
                .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
                .header("Accept", "application/json")
                .patch(json.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val res = executeJson(req) ?: return
            if (res.code == 401) onUnauthorized()
            if (res.code != 404) return

            val batchRow = JSONObject(body).apply { put("series_id", seriesId) }
            val batchArr = JSONArray().put(batchRow).toString()
            val addReq = Request.Builder()
                .url("${TrackerOAuthConfig.MANGABAKA_API}/v1/my/library/batch")
                .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
                .header("Accept", "application/json")
                .post(batchArr.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val addRes = executeJson(addReq)
            Log.d(TAG, "[mb] add $seriesId -> ${addRes?.code}")
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    private fun canWrite(kind: MediaKind): Boolean = isConnected && kind == MediaKind.MANGA

    override suspend fun markWatching(
        malId: Int?,
        title: String?,
        tmdbId: Int?,
        tmdbIsTv: Boolean,
        imdbId: String?,
        kind: MediaKind,
    ) {
        if (!canWrite(kind)) return
        val id = seriesIdFor(malId = malId, title = title) ?: return
        patch(id, mapOf("state" to statusOut.getValue(WatchStatus.WATCHING)))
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
        if (!canWrite(kind)) return
        val id = seriesIdFor(malId = malId, title = title, novel = novel) ?: return
        patch(
            id,
            mapOf(
                "progress_chapter" to episode,
                "state" to statusOut.getValue(WatchStatus.WATCHING),
            ),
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
        if (!canWrite(kind)) return
        val id = seriesIdFor(malId = malId, title = title) ?: return
        patch(id, mapOf("state" to statusOut.getValue(status)))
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
        if (!canWrite(kind)) return
        val id = seriesIdFor(malId = malId, title = title, pinnedId = pinnedId) ?: return
        val body = linkedMapOf<String, Any?>()
        if (status != null) body["state"] = statusOut.getValue(status)
        if (progress != null) body["progress_chapter"] = progress
        if (score != null) body["rating"] = ratingOut(score)
        patch(id, body)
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
        if (!canWrite(kind)) return
        val id = seriesIdFor(malId = malId, title = title, pinnedId = pinnedId) ?: return
        val req = Request.Builder()
            .url("${TrackerOAuthConfig.MANGABAKA_API}/v1/my/library/$id")
            .header("Authorization", "Bearer ${box["accessToken"] ?: ""}")
            .header("Accept", "application/json")
            .delete()
            .build()
        withContext(Dispatchers.IO) {
            try {
                client.newCall(req).execute().use { }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    override suspend fun searchEntries(
        query: String,
        kind: MediaKind,
    ): List<TrackerSearchResult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return try {
            val url = "${TrackerOAuthConfig.MANGABAKA_API}/v1/series/search"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("q", q)
                .build()
            val d = executeJson(Request.Builder().url(url).get().build())?.data as? Map<*, *>
            val rows = d?.get("data") as? List<*> ?: return emptyList()
            rows.mapNotNull { r ->
                val rm = r as? Map<*, *> ?: return@mapNotNull null
                val id = rm["id"] ?: return@mapNotNull null
                val title = "${rm["title"] ?: ""}"
                if (title.isEmpty()) return@mapNotNull null
                TrackerSearchResult(
                    trackerName = displayName,
                    id = "$id",
                    title = title,
                    cover = rm["cover"] as? String,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    // ── Session relay (TV) ─────────────────────────────────────────────────────

    override fun exportSession(): Map<String, Any?>? {
        val token = box["accessToken"] as? String
        if (token.isNullOrEmpty()) return null
        return linkedMapOf(
            "accessToken" to token,
            "refreshToken" to box["refreshToken"],
            "expiresAt" to (box["expiresAt"] as? Number)?.toLong(),
            "viewerName" to box["viewerName"],
            "viewerAvatar" to box["viewerAvatar"],
        )
    }

    override suspend fun importSession(session: Map<String, Any?>) {
        for (k in listOf("accessToken", "refreshToken", "expiresAt", "viewerName", "viewerAvatar")) {
            val v = session[k]
            if (v != null) box.put(k, v)
        }
        notifyListeners()
    }

    private suspend fun executeJson(req: Request): HttpResult? = withContext(Dispatchers.IO) {
        try {
            client.newCall(req).execute().use { res ->
                val code = res.code
                if (code >= 500) return@use null
                val raw = res.body?.string().orEmpty()
                val data = if (raw.isEmpty()) null else AniListApi.jsonObjectToMap(JSONObject(raw))
                HttpResult(code, data)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private data class HttpResult(val code: Int, val data: Any?)

    companion object {
        const val BOX_NAME = "mangabaka"
        private const val TAG = "MangaBakaService"
        private const val OAUTH_TIMEOUT_MS = 3 * 60_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val secureRandom = SecureRandom()

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }

        val statusOut: Map<WatchStatus, String> = mapOf(
            WatchStatus.PLANNING to "plan_to_read",
            WatchStatus.WATCHING to "reading",
            WatchStatus.COMPLETED to "completed",
            WatchStatus.PAUSED to "paused",
            WatchStatus.DROPPED to "dropped",
        )

        fun statusFrom(raw: Any?): WatchStatus = when ("$raw".lowercase().trim()) {
            "reading", "watching", "current" -> WatchStatus.WATCHING
            "completed", "finished", "read" -> WatchStatus.COMPLETED
            "paused", "on_hold", "on-hold" -> WatchStatus.PAUSED
            "dropped" -> WatchStatus.DROPPED
            else -> WatchStatus.PLANNING
        }

        fun ratingOut(appScore: Double): Int = (appScore * 10.0).roundToInt().coerceIn(0, 100)

        fun ratingIn(mangabakaRating: Double): Double = (mangabakaRating / 10.0).coerceIn(0.0, 10.0)

        /** RFC 7636 code verifier: 32 random bytes base64url unpadded -> 43 chars. */
        fun newVerifier(): String {
            val bytes = ByteArray(32).also { secureRandom.nextBytes(it) }
            return bytes.toByteString().base64Url().replace("=", "")
        }

        /** S256 challenge: unpadded base64url(SHA-256(ASCII(verifier))). */
        fun challengeFor(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(verifier.toByteArray(Charsets.US_ASCII))
            return digest.toByteString().base64Url().replace("=", "")
        }

        private fun coverUrl(cover: Any?): String {
            if (cover is String) return cover
            val map = cover as? Map<*, *> ?: return ""
            for (k in listOf("x350", "x250", "x150")) {
                val v = map[k] as? Map<*, *> ?: continue
                val u = v["x1"] ?: v["x2"]
                if (u is String && u.isNotEmpty()) return u
            }
            val raw = map["raw"] as? Map<*, *>
            val rawUrl = raw?.get("url")
            return if (rawUrl is String) rawUrl else ""
        }

        private fun sourceId(series: Map<*, *>, key: String): Int? {
            val src = series["source"] as? Map<*, *> ?: return null
            val entry = src[key] as? Map<*, *> ?: return null
            val id = entry["id"]
            return (id as? Number)?.toInt() ?: "$id".toIntOrNull()
        }
    }
}
