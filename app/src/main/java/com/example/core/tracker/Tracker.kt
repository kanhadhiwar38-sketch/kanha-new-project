/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tracker/tracker.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tracker

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import com.example.core.di.sl
import com.example.core.models.HomeRowTrackerItem
import com.example.core.models.MediaItem
import com.example.core.models.WatchStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Which list a tracker write/read targets.
 *
 * [MOVIE] and [TV] exist for Simkl, the only tracker with a movie/TV catalogue
 * — AniList and MAL index anime and manga only, and return nothing for them
 * rather than answering a movie query from their anime catalogue. Note an
 * ANIME film is still [ANIME]; these two mean a TMDB movie/series.
 */
enum class MediaKind(val wireName: String) {
    ANIME("anime"),
    MANGA("manga"),
    MOVIE("movie"),
    TV("tv"),
}

/**
 * Parse a persisted [MediaKind] name (e.g. from a stored queue entry).
 * Null/unknown -> [MediaKind.ANIME].
 */
fun mediaKindFromName(name: String?): MediaKind =
    MediaKind.entries.firstOrNull { it.wireName == name || it.name.equals(name, ignoreCase = true) }
        ?: MediaKind.ANIME

/**
 * One entry of the user's library read back from a tracker (AniList/MAL/Simkl/MangaBaka).
 * [item] is a METADATA STUB — title/cover/ids only, with `url`/`sourceId` empty.
 */
data class TrackerListItem(
    val item: MediaItem,
    val status: WatchStatus,
    val progress: Int? = null,
    val score: Double? = null,
    val tmdbIsTv: Boolean = false,
    val updatedAtMs: Long? = null,
    val isPrivate: Boolean = false,
    val customLists: List<String> = emptyList(),
    val totalEpisodes: Int? = null,
    val nextAiringEpisode: Int? = null,
    val isUnreleased: Boolean = false,
) : HomeRowTrackerItem

/**
 * The user's current entry for ONE title, read back from a tracker to fill the
 * sync sheet. Any field may be null when the tracker doesn't expose it.
 */
data class TrackerEntry(
    val trackerName: String,
    val onList: Boolean = false,
    val isPrivate: Boolean = false,
    val title: String? = null,
    val status: WatchStatus? = null,
    val score: Double? = null,
    val progress: Int? = null,
    val maxEpisodes: Int? = null,
    val chapters: Int? = null,
    val nextAiringEpisode: Int? = null,
    val nextAiringAtMs: Long? = null,
    val url: String? = null,
)

/**
 * A candidate match from a tracker's search — used by the "fix wrong match"
 * picker to rebind a show to the correct tracker entry.
 */
data class TrackerSearchResult(
    val trackerName: String,
    val id: String,
    val title: String,
    val cover: String? = null,
    val subtitle: String? = null,
    val maxEpisodes: Int? = null,
)

/**
 * Lightweight listener contract matching Flutter's `Listenable` / `ChangeNotifier`
 * alongside Kotlin [StateFlow] revision tracking.
 */
interface TrackerListenable {
    val stateRevision: StateFlow<Int>
    fun addListener(listener: () -> Unit)
    fun removeListener(listener: () -> Unit)
}

open class BaseTrackerListenable : TrackerListenable {
    private val _stateRevision = MutableStateFlow(0)
    override val stateRevision: StateFlow<Int> = _stateRevision.asStateFlow()

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    override fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    override fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    protected fun notifyListeners() {
        _stateRevision.value++
        for (listener in listeners) {
            try {
                listener()
            } catch (_: Throwable) {
            }
        }
    }
}

/**
 * A list/progress tracker the app can sync to (AniList, MyAnimeList, Simkl, MangaBaka).
 * All write ops are best-effort and self-gating.
 */
interface Tracker : TrackerListenable {
    val displayName: String
    val supportsReading: Boolean
    val isConnected: Boolean
    val viewerName: String?
    val viewerAvatar: String?
    var autoSync: Boolean

    suspend fun connect(): Boolean
    suspend fun disconnect()

    suspend fun markWatching(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        kind: MediaKind = MediaKind.ANIME,
    )

    suspend fun scrobble(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        episode: Int,
        season: Int? = null,
        seasonEpisode: Int? = null,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    )

    suspend fun setStatus(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        status: WatchStatus,
        kind: MediaKind = MediaKind.ANIME,
    )

    suspend fun removeFromList(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        pinnedId: String? = null,
        kind: MediaKind = MediaKind.ANIME,
    )

    suspend fun fetchList(): List<TrackerListItem>

    suspend fun fetchEntry(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        pinnedId: String? = null,
        kind: MediaKind = MediaKind.ANIME,
        novel: Boolean = false,
    ): TrackerEntry?

    suspend fun updateEntry(
        malId: Int? = null,
        title: String? = null,
        tmdbId: Int? = null,
        tmdbIsTv: Boolean = false,
        imdbId: String? = null,
        pinnedId: String? = null,
        status: WatchStatus? = null,
        score: Double? = null,
        progress: Int? = null,
        isPrivate: Boolean? = null,
        kind: MediaKind = MediaKind.ANIME,
    )

    suspend fun searchEntries(
        query: String,
        kind: MediaKind = MediaKind.ANIME,
    ): List<TrackerSearchResult>

    fun exportSession(): Map<String, Any?>?
    suspend fun importSession(session: Map<String, Any?>)
}

/**
 * Shared tracker OAuth constants and runtime secret accessors backed by
 * [BuildConfig] (populated from `.env` / AI Studio Secrets panel).
 */
object TrackerOAuthConfig {
    const val REDIRECT_SCHEME = "zangetsu"
    const val ANILIST_REDIRECT_HOST = "anilist-auth"
    const val ANILIST_REDIRECT_URI = "$REDIRECT_SCHEME://$ANILIST_REDIRECT_HOST"

    const val MAL_REDIRECT_HOST = "mal-auth"
    const val MAL_REDIRECT_URI = "$REDIRECT_SCHEME://$MAL_REDIRECT_HOST"

    const val SIMKL_REDIRECT_HOST = "simkl-auth"
    const val SIMKL_REDIRECT_URI = "$REDIRECT_SCHEME://$SIMKL_REDIRECT_HOST"

    const val MANGABAKA_REDIRECT_HOST = "mangabaka-auth"
    const val MANGABAKA_REDIRECT_URI = "$REDIRECT_SCHEME://$MANGABAKA_REDIRECT_HOST"
    const val MANGABAKA_AUTHORIZE_URL = "https://mangabaka.org/auth/oauth2/authorize"
    const val MANGABAKA_TOKEN_URL = "https://mangabaka.org/auth/oauth2/token"
    const val MANGABAKA_REVOKE_URL = "https://mangabaka.org/auth/oauth2/revoke"
    const val MANGABAKA_API = "https://api.mangabaka.org"
    const val MANGABAKA_SCOPES = "openid profile library.read library.write offline_access"

    private fun cleanSecret(raw: String, placeholder: String): String =
        raw.trim().takeIf { it.isNotEmpty() && it != placeholder }.orEmpty()

    val anilistClientId: String
        get() = cleanSecret(BuildConfig.ANILIST_CLIENT_ID, "MY_ANILIST_CLIENT_ID")

    val malClientId: String
        get() = cleanSecret(BuildConfig.MAL_CLIENT_ID, "MY_MAL_CLIENT_ID")

    val simklClientId: String
        get() = cleanSecret(BuildConfig.SIMKL_CLIENT_ID, "MY_SIMKL_CLIENT_ID")

    val simklClientSecret: String
        get() = cleanSecret(BuildConfig.SIMKL_CLIENT_SECRET, "MY_SIMKL_CLIENT_SECRET")

    val mangabakaClientId: String
        get() = cleanSecret(BuildConfig.MANGABAKA_CLIENT_ID, "MY_MANGABAKA_CLIENT_ID")
}

/**
 * In-process deep-link dispatcher replacing `app_links` for tracker OAuth
 * callbacks (`zangetsu://anilist-auth`, `mal-auth`, `simkl-auth`, `mangabaka-auth`).
 */
object TrackerDeepLinkBus {
    private val _links = MutableSharedFlow<Uri>(replay = 0, extraBufferCapacity = 16)
    val links: SharedFlow<Uri> = _links.asSharedFlow()

    @Volatile
    var initialUri: Uri? = null
        private set

    fun emit(uri: Uri) {
        initialUri = uri
        _links.tryEmit(uri)
    }

    fun consumeInitialUri(): Uri? {
        val u = initialUri
        initialUri = null
        return u
    }
}

/**
 * Hook for launching an external OAuth URL in the user's browser and showing
 * transient status banners (wired to UI messenger once migrated).
 */
object TrackerPlatformHooks {
    private const val TAG = "TrackerPlatformHooks"

    @Volatile
    var launchExternalUrl: (String) -> Boolean = { url ->
        val ctx = sl.getOrNull<Context>()
        if (ctx == null) {
            Log.w(TAG, "Context not registered; cannot launch OAuth URL")
            false
        } else {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(intent)
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to open external OAuth URL: ${t.message}")
                false
            }
        }
    }

    @Volatile
    var showGlobalSnack: (String) -> Unit = { message ->
        Log.i(TAG, message)
    }
}
