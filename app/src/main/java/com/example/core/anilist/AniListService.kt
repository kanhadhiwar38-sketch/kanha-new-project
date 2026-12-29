/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/anilist/anilist_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.anilist

import android.net.Uri
import android.util.Log
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.models.watchStatusFromAniList
import com.example.core.tracker.BaseTrackerListenable
import com.example.core.tracker.MediaKind
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerDeepLinkBus
import com.example.core.tracker.TrackerEntry
import com.example.core.tracker.TrackerListItem
import com.example.core.tracker.TrackerOAuthConfig
import com.example.core.tracker.TrackerPlatformHooks
import com.example.core.tracker.TrackerSearchResult
import com.example.core.tracker.mediaKindFromName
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLDecoder
import kotlin.math.roundToInt

private enum class AniListScrobbleResult { SYNCED, SKIPPED, UNMATCHED, FAILED }

/**
 * Which [ProviderType] an AniList media of [kind] with this `format` belongs
 * to. AniList files light novels under `MANGA` (`format: NOVEL`).
 */
fun aniListProviderType(kind: MediaKind, format: String?): ProviderType {
    if (kind != MediaKind.MANGA) return ProviderType.ANIME
    return if (format == "NOVEL") ProviderType.NOVEL else ProviderType.MANGA
}

/**
 * Parse a `MediaListCollection` response into library stubs.
 * The `malId` dedupe set is per-call on purpose (MAL anime and manga ids overlap).
 */
fun parseAniListCollection(data: Any?, kind: MediaKind): List<TrackerListItem> {
    val root = data as? Map<*, *> ?: return emptyList()
    val dataNode = root["data"] as? Map<*, *> ?: return emptyList()
    val collection = dataNode["MediaListCollection"] as? Map<*, *> ?: return emptyList()
    val lists = collection["lists"] as? List<*> ?: return emptyList()

    val out = ArrayList<TrackerListItem>()
    val seen = HashSet<Int>()
    var idx = 0
    for (list in lists) {
        val entries = (list as? Map<*, *>)?.get("entries") as? List<*> ?: continue
        for (rawEntry in entries) {
            val e = rawEntry as? Map<*, *> ?: continue
            val status = watchStatusFromAniList(e["status"] as? String) ?: continue
            val media = e["media"] as? Map<*, *> ?: continue
            val malId = (media["idMal"] as? Number)?.toInt()
            if (malId != null && !seen.add(malId)) continue

            val t = media["title"]
            val title = aniListTitle(t, titleLanguagePref) ?: "Unknown"
            val altTitle = aniListAltTitle(t, title)
            val cover = (media["coverImage"] as? Map<*, *>)?.get("large") as? String
            val rawScore = (e["score"] as? Number)?.toDouble()
            val score = if (rawScore == null || rawScore == 0.0) null else rawScore
            val anilistId = (media["id"] as? Number)?.toInt()
            val key = malId ?: anilistId ?: idx

            val customLists = ArrayList<String>()
            val rawLists = e["customLists"]
            if (rawLists is List<*>) {
                for (entry in rawLists) {
                    if (entry is Map<*, *>) {
                        if (entry["enabled"] == true && entry["name"] is String) {
                            customLists.add(entry["name"] as String)
                        }
                    } else if (entry is String) {
                        customLists.add(entry)
                    }
                }
            }

            val updatedSec = (e["updatedAt"] as? Number)?.toLong()
            val updatedAtMs = if (updatedSec == null || updatedSec <= 0L) null else updatedSec * 1000L
            val totalEps = ((media["episodes"] as? Number) ?: (media["chapters"] as? Number))?.toInt()
            val nextAir = ((media["nextAiringEpisode"] as? Map<*, *>)?.get("episode") as? Number)?.toInt()

            out.add(
                TrackerListItem(
                    item = MediaItem(
                        id = if (kind == MediaKind.MANGA) {
                            "tracker:anilist:manga:$key"
                        } else {
                            "tracker:anilist:$key"
                        },
                        title = title,
                        englishTitle = altTitle,
                        cover = cover,
                        url = "",
                        type = aniListProviderType(kind, media["format"] as? String),
                        sourceId = "",
                        malId = malId,
                        anilistId = anilistId,
                    ),
                    status = status,
                    progress = (e["progress"] as? Number)?.toInt(),
                    score = score,
                    customLists = customLists,
                    isPrivate = e["private"] == true,
                    updatedAtMs = updatedAtMs,
                    totalEpisodes = totalEps,
                    nextAiringEpisode = nextAir,
                    isUnreleased = media["status"] == "NOT_YET_RELEASED",
                ),
            )
            idx++
        }
    }
    return out
}

/**
 * Facade for the AniList integration. Owns the OAuth connect flow (browser +
 * deep-link capture), the persisted session, and the auto-scrobbler.
 */
class AniListService(
    private val client: OkHttpClient,
    private val isTv: Boolean = false,
) : BaseTrackerListenable(), Tracker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store: AniListStore = AniListStore()
    val api: AniListApi = AniListApi(client) { store.token }

    private var linkJob: Job? = null
    @Volatile
    private var pending: CompletableDeferred<Boolean>? = null
    private var titleLanguageSeeded = false

    init {
        if (!isTv) {
            linkJob = scope.launch {
                TrackerDeepLinkBus.links.collect { uri -> onLink(uri) }
            }
            TrackerDeepLinkBus.initialUri?.let { uri ->
                if (uri.scheme == TrackerOAuthConfig.REDIRECT_SCHEME &&
                    uri.host == TrackerOAuthConfig.ANILIST_REDIRECT_HOST
                ) {
                    TrackerDeepLinkBus.consumeInitialUri()
                    scope.launch { onLink(uri) }
                }
            }
        }
    }

    override val displayName: String = "AniList"
    override val supportsReading: Boolean = true
    override val isConnected: Boolean
        get() = store.hasValidToken && store.viewerId != null
    override val viewerName: String?
        get() = store.viewerName
    override val viewerAvatar: String?
        get() = store.viewerAvatar
    override var autoSync: Boolean
        get() = store.autoSync
        set(value) {
            store.autoSync = value
            notifyListeners()
        }

    // ── OAuth connect ──────────────────────────────────────────────────────────

    internal suspend fun onLink(uri: Uri) {
        if (uri.scheme != TrackerOAuthConfig.REDIRECT_SCHEME ||
            uri.host != TrackerOAuthConfig.ANILIST_REDIRECT_HOST
        ) {
            return
        }
        handleRedirect(uri)
    }

    private suspend fun handleRedirect(uri: Uri) {
        val params = parseFragmentParams(uri.fragment)
        val token = params["access_token"]
        if (token.isNullOrEmpty()) {
            resolvePending(false)
            return
        }
        val expiresIn = params["expires_in"]?.toLongOrNull() ?: 0L
        val expiresAt = if (expiresIn > 0L) System.currentTimeMillis() + expiresIn * 1000L else 0L
        store.saveSession(token = token, expiresAt = expiresAt)
        val v = api.viewer()
        if (v == null) {
            store.clearSession()
            notifyListeners()
            resolvePending(false)
            return
        }
        store.saveViewer(id = v.id, name = v.name, avatar = v.avatar)
        v.titleLanguage?.let { lang ->
            TitleLanguageHooks.seedTitleLanguage(lang)
        }
        notifyListeners()
        resolvePending(true)
        flushPending()
    }

    private fun resolvePending(ok: Boolean) {
        val p = pending
        pending = null
        if (p != null && !p.isCompleted) {
            p.complete(ok)
        }
    }

    override suspend fun connect(): Boolean {
        val clientId = TrackerOAuthConfig.anilistClientId
        if (clientId.isEmpty()) {
            Log.w(TAG, "ANILIST_CLIENT_ID is not configured")
            return false
        }
        val authUrl =
            "https://anilist.co/api/v2/oauth/authorize" +
                "?client_id=$clientId&response_type=token"
        val deferred = CompletableDeferred<Boolean>()
        pending = deferred
        val launched = TrackerPlatformHooks.launchExternalUrl(authUrl)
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

    override suspend fun disconnect() {
        store.clearSession()
        notifyListeners()
    }

    // ── Media resolution ───────────────────────────────────────────────────────

    private suspend fun resolveByMal(
        malId: Int,
        kind: MediaKind = MediaKind.ANIME,
    ): AniListMediaMatch? {
        val cached = store.cachedMediaId(malId, kind)
        if (cached != null) {
            return AniListMediaMatch(id = cached, episodes = store.cachedEpisodes(cached, kind))
        }
        val m = api.mediaByMalId(malId, kind = kind) ?: return null
        store.cacheMediaId(malId, m.id, kind)
        m.episodes?.let { store.cacheEpisodes(m.id, it, kind) }
        return m
    }

    private suspend fun resolveByTitle(
        title: String,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ): AniListMediaMatch? {
        val trimmed = title.trim().lowercase()
        if (trimmed.isEmpty()) return null
        val key = if (novel) "novel:$trimmed" else trimmed
        val cached = store.cachedMediaIdByTitle(key, kind)
        if (cached != null) {
            return AniListMediaMatch(id = cached, episodes = store.cachedEpisodes(cached, kind))
        }
        val m: AniListMediaMatch? = if (novel) {
            val results = api.searchMedia(title, kind = kind, novelFormat = true, perPage = 1)
            val top = results.firstOrNull()
            val id = (top?.get("id") as? Number)?.toInt()
            if (id == null) {
                null
            } else {
                AniListMediaMatch(id = id, episodes = (top["chapters"] as? Number)?.toInt())
            }
        } else {
            api.mediaBySearch(title, kind = kind)
        }
        if (m == null) return null
        store.cacheMediaIdByTitle(key, m.id, kind)
        m.episodes?.let { store.cacheEpisodes(m.id, it, kind) }
        return m
    }

    private suspend fun resolveMedia(
        malId: Int?,
        title: String?,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ): AniListMediaMatch? {
        if (malId != null) {
            resolveByMal(malId, kind)?.let { return it }
        }
        if (!title.isNullOrBlank()) {
            return resolveByTitle(title, kind, novel)
        }
        return null
    }

    // ── Scrobbling ─────────────────────────────────────────────────────────────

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
        if (malId == null && title.isNullOrBlank()) return
        val r = scrobbleResolved(
            malId = malId,
            title = title,
            episode = episode,
            kind = kind,
            novel = novel,
        )
        Log.d(TAG, "[AniList] scrobble ep$episode (mal=$malId title=\"$title\") -> $r")
        if (r == AniListScrobbleResult.FAILED) {
            TrackerPlatformHooks.showGlobalSnack("AniList sync failed — will retry")
        }
    }

    private suspend fun scrobbleResolved(
        malId: Int?,
        title: String?,
        episode: Int,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ): AniListScrobbleResult {
        val media = resolveMedia(malId, title, kind, novel)
        if (media == null) {
            Log.d(TAG, "[AniList] no AniList match for mal=$malId title=\"$title\"")
            return AniListScrobbleResult.UNMATCHED
        }
        val mediaId = media.id
        val total = media.episodes
        if (episode <= store.scrobbledProgress(mediaId)) return AniListScrobbleResult.SKIPPED
        var progress = episode
        if (total != null && total > 0 && progress > total) progress = total
        val status = if (total != null && total > 0 && progress >= total) "COMPLETED" else "CURRENT"
        val ok = api.saveProgress(mediaId = mediaId, progress = progress, status = status)
        return if (ok) {
            store.setScrobbledProgress(mediaId, progress)
            store.removePending(malId = malId, title = title, kind = kind, novel = novel)
            AniListScrobbleResult.SYNCED
        } else {
            store.queueScrobble(malId = malId, title = title, episode = episode, kind = kind, novel = novel)
            AniListScrobbleResult.FAILED
        }
    }

    suspend fun flushPending() {
        if (!isConnected) return
        for (p in store.pendingScrobbles) {
            val episode = (p["episode"] as? Number)?.toInt() ?: continue
            val r = scrobbleResolved(
                malId = (p["malId"] as? Number)?.toInt(),
                title = p["title"] as? String,
                episode = episode,
                kind = mediaKindFromName(p["kind"] as? String),
                novel = (p["novel"] as? Boolean) ?: false,
            )
            if (r == AniListScrobbleResult.FAILED) break
        }
    }

    // ── List status ────────────────────────────────────────────────────────────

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
        val media = resolveMedia(malId, title, kind) ?: return
        val total = media.episodes
        if (status == WatchStatus.COMPLETED && total != null && total > 0) {
            val ok = api.saveProgress(mediaId = media.id, progress = total, status = "COMPLETED")
            if (ok) store.setScrobbledProgress(media.id, total)
        } else {
            api.saveStatus(mediaId = media.id, status = status.anilist)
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
        if (malId == null && title.isNullOrBlank()) return
        val media = resolveMedia(malId, title, kind) ?: return
        val total = media.episodes
        if (total != null && total > 0 && store.scrobbledProgress(media.id) >= total) {
            return
        }
        val ok = api.saveStatus(mediaId = media.id, status = "CURRENT")
        Log.d(TAG, "[AniList] markWatching (mal=$malId title=\"$title\") -> $ok")
    }

    // ── Library read-back ──────────────────────────────────────────────────────

    override suspend fun fetchList(): List<TrackerListItem> {
        val user = store.viewerName
        if (!isConnected || user.isNullOrEmpty()) return emptyList()
        seedTitleLanguageOnce()
        return coroutineScope {
            val anime = async { fetchListOf(MediaKind.ANIME, user) }
            val manga = async { fetchListOf(MediaKind.MANGA, user) }
            anime.await() + manga.await()
        }
    }

    private suspend fun seedTitleLanguageOnce() {
        if (titleLanguageSeeded) return
        try {
            val lang = api.viewer()?.titleLanguage
            if (lang != null) TitleLanguageHooks.seedTitleLanguage(lang)
            titleLanguageSeeded = true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Offline or AniList down — retry next load.
        }
    }

    private suspend fun fetchListOf(kind: MediaKind, user: String): List<TrackerListItem> {
        val tok = store.token ?: return emptyList()
        val payload = JSONObject().apply {
            put("query", mediaListCollectionQuery(kind))
            put("variables", JSONObject().apply { put("u", user) })
        }.toString()
        val req = Request.Builder()
            .url(AniListGraphql.ENDPOINT)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $tok")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(req).execute().use { res ->
                    if (res.code >= 500) return@use emptyList()
                    val bodyStr = res.body?.string().orEmpty()
                    if (bodyStr.isEmpty()) return@use emptyList()
                    parseAniListCollection(AniListApi.jsonObjectToMap(JSONObject(bodyStr)), kind)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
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
        val mediaId = pinnedId?.toIntOrNull()
            ?: resolveMedia(malId, title, kind)?.id
            ?: return
        api.deleteEntry(mediaId)
        store.setScrobbledProgress(mediaId, 0)
    }

    // ── Custom lists (AniList only) ────────────────────────────────────────────

    suspend fun customListNames(kind: MediaKind = MediaKind.ANIME): List<String> {
        if (!isConnected) return emptyList()
        return try {
            api.customListNames(kind)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun createCustomList(
        name: String,
        kind: MediaKind = MediaKind.ANIME,
    ): List<String>? {
        if (!isConnected) return null
        return try {
            api.addCustomList(kind, name)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "[AniList] createCustomList failed: $t")
            null
        }
    }

    suspend fun setCustomLists(
        malId: Int? = null,
        title: String? = null,
        pinnedId: String? = null,
        names: List<String>,
        kind: MediaKind = MediaKind.ANIME,
    ): Boolean {
        if (!isConnected) return false
        val mediaId = pinnedId?.toIntOrNull()
            ?: resolveMedia(malId, title, kind)?.id
        if (mediaId == null) {
            Log.w(TAG, "[AniList] setCustomLists: could not resolve media (malId=$malId title=\"$title\")")
            return false
        }
        return try {
            api.saveCustomLists(mediaId, names)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "[AniList] setCustomLists failed: $t")
            false
        }
    }

    // ── Single-entry read/write + search ───────────────────────────────────────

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
        val mediaId = pinnedId?.toIntOrNull()
            ?: resolveMedia(malId, title, kind, novel)?.id
            ?: return null
        val m = api.mediaEntry(mediaId, kind = kind) ?: return null
        val entry = m["mediaListEntry"] as? Map<*, *>
        val na = m["nextAiringEpisode"] as? Map<*, *>
        val airAtSec = (na?.get("airingAt") as? Number)?.toLong()
        val rawScore = (entry?.get("score") as? Number)?.toDouble()
        return TrackerEntry(
            trackerName = displayName,
            onList = entry != null,
            isPrivate = entry?.get("private") == true,
            url = "https://anilist.co/${if (kind == MediaKind.MANGA) "manga" else "anime"}/$mediaId",
            title = aniListTitle(m["title"], titleLanguagePref),
            status = watchStatusFromAniList(entry?.get("status") as? String),
            score = if (rawScore == null || rawScore == 0.0) null else rawScore,
            progress = (entry?.get("progress") as? Number)?.toInt(),
            maxEpisodes = (m["episodes"] as? Number)?.toInt(),
            chapters = (m["chapters"] as? Number)?.toInt(),
            nextAiringEpisode = (na?.get("episode") as? Number)?.toInt(),
            nextAiringAtMs = airAtSec?.let { it * 1000L },
        )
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
        if (!isConnected) {
            if (isPrivate != null) throw IllegalStateException("AniList is disconnected")
            return
        }
        val mediaId = pinnedId?.toIntOrNull()
            ?: resolveMedia(malId, title, kind)?.id
        if (mediaId == null) {
            if (isPrivate != null) throw IllegalStateException("AniList entry not found")
            return
        }
        val ok = api.saveEntry(
            mediaId = mediaId,
            status = status?.anilist,
            isPrivate = isPrivate,
            progress = progress,
            scoreRaw = score?.let { (it * 10.0).roundToInt().coerceIn(0, 100) },
        )
        if (!ok && isPrivate != null) {
            throw IllegalStateException("Could not update AniList privacy")
        }
        if (ok && progress != null) {
            store.setScrobbledProgress(mediaId, progress)
        }
    }

    override suspend fun searchEntries(
        query: String,
        kind: MediaKind,
    ): List<TrackerSearchResult> = searchEntries(query, kind, novelFormat = false)

    suspend fun searchEntries(
        query: String,
        kind: MediaKind = MediaKind.ANIME,
        novelFormat: Boolean = false,
    ): List<TrackerSearchResult> {
        if (kind == MediaKind.MOVIE || kind == MediaKind.TV) return emptyList()
        if (query.trim().isEmpty()) return emptyList()
        val results = api.searchMedia(query, kind = kind, novelFormat = novelFormat)
        return results.mapNotNull { m ->
            val id = m["id"] ?: return@mapNotNull null
            TrackerSearchResult(
                trackerName = displayName,
                id = "$id",
                title = aniListTitle(m["title"], titleLanguagePref) ?: "Unknown",
                cover = (m["coverImage"] as? Map<*, *>)?.get("medium") as? String,
                subtitle = searchSubtitle(m),
                maxEpisodes = (m["episodes"] as? Number)?.toInt(),
            )
        }
    }

    override fun exportSession(): Map<String, Any?>? = store.exportSession()

    override suspend fun importSession(session: Map<String, Any?>) {
        store.importSession(session)
        notifyListeners()
    }

    fun dispose() {
        linkJob?.cancel()
        linkJob = null
    }

    companion object {
        private const val TAG = "AniListService"
        private const val OAUTH_TIMEOUT_MS = 3 * 60_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun parseFragmentParams(fragment: String?): Map<String, String> {
            if (fragment.isNullOrEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (pair in fragment.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val k = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
                val v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                out[k] = v
            }
            return out
        }

        private fun searchSubtitle(m: Map<String, Any?>): String? {
            val format = (m["format"] as? String)?.replace('_', ' ')
            val year = (m["seasonYear"] as? Number)?.toInt()
            val parts = buildList {
                if (!format.isNullOrEmpty()) add(format)
                if (year != null) add("$year")
            }
            return if (parts.isEmpty()) null else parts.joinToString(" · ")
        }
    }
}
