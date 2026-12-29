/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/discord/discord_rpc.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.discord

import android.net.Uri
import android.util.Log
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.privacy.IncognitoMode
import com.example.core.tracker.TrackerDeepLinkBus
import com.example.core.tracker.TrackerPlatformHooks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Exact Kotlin port of `DiscordRpc` from
 * `lib/core/discord/discord_rpc.dart`.
 *
 * Discord Rich Presence controller backed by OAuth2 PKCE + Gateway v10 (or the
 * native Discord Social SDK when attached via [DiscordSdkHooks]).
 */
class DiscordRpc(
    private val httpClient: OkHttpClient = OkHttpClient(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private var linkJob: Job? = null
    private var incognitoJob: Job? = null

    @Volatile
    private var pendingAuth: CompletableDeferred<Boolean>? = null

    @Volatile
    private var handlingRedirect: Boolean = false

    @Volatile
    var lastAuthError: String? = null
        private set

    @Volatile
    private var gateway: DiscordGateway? = null

    @Volatile
    private var accessToken: String? = null

    @Volatile
    private var enabledState: Boolean = false

    @Volatile
    private var foreground: Boolean = true

    @Volatile
    private var current: DiscordActivity? = null

    private val presenceRevision = AtomicInteger(0)
    private val assetCache = ConcurrentHashMap<String, String>()
    private var clearJob: Job? = null
    private var presenceSendJob: Job? = null

    val enabled: Boolean
        get() = enabledState

    val loggedIn: Boolean
        get() = !accessToken.isNullOrEmpty()

    val username: String
        get() = (box["username"] as? String).orEmpty()

    val displayName: String
        get() = (box["displayName"] as? String).orEmpty()

    val avatarUrl: String
        get() = (box["avatarUrl"] as? String).orEmpty()

    private val allowed: Boolean
        get() = enabledState && loggedIn && DiscordConfig.configured && !IncognitoMode.on

    private val canRun: Boolean
        get() = allowed

    private val skipReason: String
        get() = when {
            !DiscordConfig.configured -> "app id not configured"
            !loggedIn -> "not logged in"
            !enabledState -> "rich presence toggle off"
            IncognitoMode.on -> "incognito"
            else -> "ok"
        }

    suspend fun start() {
        init()
        enabledState = (box["enabled"] as? Boolean) ?: false
        accessToken = box["accessToken"] as? String
        DiscordTokenStore.clear()
        if (incognitoJob == null) {
            incognitoJob = scope.launch {
                var first = true
                IncognitoMode.notifier.collect {
                    if (first) {
                        first = false
                        return@collect
                    }
                    onIncognitoChanged()
                }
            }
        }
        Log.d(
            TAG,
            "[discord] start enabled=$enabledState loggedIn=$loggedIn " +
                "configured=${DiscordConfig.configured} incognito=${IncognitoMode.on} " +
                "foreground=$foreground -> $skipReason",
        )
        if (canRun) {
            scope.launch { connectGateway() }
        }
    }

    private fun onIncognitoChanged() {
        Log.d(TAG, "[discord] incognito=${IncognitoMode.on}")
        if (canRun) {
            scope.launch { connectGateway() }
        } else {
            scope.launch { disconnectGateway() }
        }
    }

    suspend fun setEnabled(value: Boolean) {
        enabledState = value
        box.put("enabled", value)
        Log.d(TAG, "[discord] setEnabled $value")
        if (canRun) {
            scope.launch { connectGateway() }
        } else {
            if (!value) current = null
            scope.launch { disconnectGateway() }
        }
    }

    // ── OAuth login ──────────────────────────────────────────────────────────

    private fun ensureLinkListener() {
        if (linkJob != null) return
        TrackerDeepLinkBus.initialUri?.let { u ->
            if (DiscordAuth.isCallback(u, DiscordConfig.applicationId)) {
                TrackerDeepLinkBus.consumeInitialUri()
                onLink(u)
            }
        }
        linkJob = scope.launch {
            TrackerDeepLinkBus.links.collect { uri -> onLink(uri) }
        }
    }

    private fun randomVerifier(len: Int): String {
        val r = SecureRandom()
        return buildString(len) {
            repeat(len) { append(PKCE_CHARS[r.nextInt(PKCE_CHARS.length)]) }
        }
    }

    suspend fun connect(): Boolean {
        val active = pendingAuth
        if (active != null) return active.await()

        val pending = CompletableDeferred<Boolean>()
        pendingAuth = pending
        lastAuthError = null
        try {
            ensureLinkListener()
            val verifier = randomVerifier(64)
            val state = randomVerifier(32)
            box.put("codeVerifier", verifier)
            box.put("oauthState", state)

            val url = DiscordAuth.authorizeUri(
                applicationId = DiscordConfig.applicationId,
                state = state,
                challenge = DiscordAuth.codeChallenge(verifier),
            )
            var opened = withTimeoutOrNull(10_000L) {
                TrackerPlatformHooks.launchExternalUrl(DiscordAuth.nativeAuthorizeUri(url).toString())
            } == true
            if (!opened) {
                opened = withTimeoutOrNull(10_000L) {
                    TrackerPlatformHooks.launchExternalUrl(url.toString())
                } == true
            }
            if (!opened) {
                lastAuthError = "Could not open Discord or the browser."
                return false
            }

            val result = withTimeoutOrNull(180_000L) { pending.await() }
            if (result == null) {
                lastAuthError = "Discord login timed out. Please try connecting again."
                return false
            }
            return result
        } catch (_: Throwable) {
            lastAuthError = lastAuthError ?: "Could not start Discord login. Please try again."
            return false
        } finally {
            if (pendingAuth === pending) {
                box.delete("codeVerifier")
                box.delete("oauthState")
                pendingAuth = null
            }
            if (!pending.isCompleted) pending.complete(false)
        }
    }

    private fun onLink(uri: Uri) {
        if (!DiscordAuth.isCallback(uri, DiscordConfig.applicationId)) return
        scope.launch { handleRedirect(uri) }
    }

    private suspend fun handleRedirect(uri: Uri) {
        val state = uri.getQueryParameter("state")
        val saved = box["oauthState"] as? String
        if (handlingRedirect || state == null || saved == null || state != saved) {
            return
        }
        handlingRedirect = true
        val pending = pendingAuth
        var ok = false
        try {
            val error = uri.getQueryParameter("error")
            if (error != null) {
                error(uri.getQueryParameter("error_description") ?: error)
            }
            val code = uri.getQueryParameter("code")
            if (code.isNullOrEmpty()) {
                error("No authorization code received.")
            }
            val verifier = box["codeVerifier"] as? String
            if (verifier.isNullOrEmpty()) {
                error("Login expired. Please try again.")
            }
            ok = exchangeCode(code, verifier)
            if (!ok) {
                lastAuthError = lastAuthError ?: "Discord could not complete login. Please try again."
            }
        } catch (t: Throwable) {
            lastAuthError = t.message?.removePrefix("Bad state: ") ?: t.toString()
        } finally {
            handlingRedirect = false
            if (pending != null && !pending.isCompleted) pending.complete(ok)
        }
    }

    private suspend fun exchangeCode(code: String, verifier: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val form = FormBody.Builder()
                    .add("client_id", DiscordConfig.applicationId)
                    .add("grant_type", "authorization_code")
                    .add("code", code)
                    .add("redirect_uri", DiscordAuth.redirectUri(DiscordConfig.applicationId))
                    .add("code_verifier", verifier)
                    .build()
                val req = Request.Builder().url(DiscordAuth.TOKEN_ENDPOINT).post(form).build()
                val (status, json) = httpClient.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    res.code to runCatching { JSONObject(body) }.getOrNull()
                }
                if (json == null || json.optString("access_token").isEmpty()) {
                    val err = json?.optString("error")?.ifEmpty { null }
                    lastAuthError = if (err == "invalid_client") {
                        "Discord app setup is incomplete. Enable Public Client in its OAuth2 settings."
                    } else {
                        "Discord could not complete login (HTTP $status${if (err == null) "" else ": $err"})."
                    }
                    return@withContext false
                }
                storeSession(json)
                fetchAccount()
                accessToken = box["accessToken"] as? String
                Log.d(TAG, "[discord] oauth login stored")
                if (canRun) scope.launch { connectGateway() }
                true
            } catch (t: Throwable) {
                Log.d(TAG, "[discord] code exchange failed: ${t.message}")
                false
            }
        }

    private fun storeSession(d: JSONObject) {
        box.put("accessToken", d.optString("access_token"))
        val refresh = d.optString("refresh_token")
        if (refresh.isNotEmpty()) {
            box.put("refreshToken", refresh)
        }
        val expiresIn = d.optLong("expires_in", 0L)
        box.put(
            "expiresAt",
            if (expiresIn > 0L) System.currentTimeMillis() + expiresIn * 1000L else 0L,
        )
    }

    suspend fun getValidAccessToken(): String? {
        val token = accessToken ?: (box["accessToken"] as? String)
        if (token.isNullOrEmpty()) return null
        val exp = (box["expiresAt"] as? Number)?.toLong() ?: 0L
        if (exp == 0L || System.currentTimeMillis() < exp - 60_000L) {
            accessToken = token
            return token
        }
        return refreshNow()
    }

    private suspend fun refreshNow(): String? = withContext(Dispatchers.IO) {
        val refresh = box["refreshToken"] as? String
        if (refresh.isNullOrEmpty()) return@withContext null
        try {
            val form = FormBody.Builder()
                .add("client_id", DiscordConfig.applicationId)
                .add("grant_type", "refresh_token")
                .add("refresh_token", refresh)
                .build()
            val req = Request.Builder().url(DiscordAuth.TOKEN_ENDPOINT).post(form).build()
            val json = httpClient.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                runCatching { JSONObject(body) }.getOrNull()
            }
            if (json == null || json.optString("access_token").isEmpty()) return@withContext null
            storeSession(json)
            val updated = box["accessToken"] as? String
            accessToken = updated
            Log.d(TAG, "[discord] token refreshed")
            updated
        } catch (t: Throwable) {
            Log.d(TAG, "[discord] refresh failed: ${t.message}")
            null
        }
    }

    private suspend fun fetchAccount() = withContext(Dispatchers.IO) {
        val token = box["accessToken"] as? String ?: return@withContext
        if (token.isEmpty()) return@withContext
        try {
            val req = Request.Builder()
                .url(DiscordAuth.ME_ENDPOINT)
                .header("Authorization", "Bearer $token")
                .build()
            val d = httpClient.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                runCatching { JSONObject(body) }.getOrNull()
            } ?: return@withContext
            val id = d.optString("id")
            val user = d.optString("username")
            val display = d.optString("global_name").ifEmpty { user }
            box.put("username", user)
            box.put("displayName", display)
            box.put("avatarUrl", DiscordAuth.avatarUrl(id, d.optString("avatar").ifEmpty { null }).orEmpty())
        } catch (t: Throwable) {
            Log.d(TAG, "[discord] profile fetch failed: ${t.message}")
        }
    }

    suspend fun logout() {
        setEnabled(false)
        for (k in listOf("accessToken", "refreshToken", "expiresAt", "username", "displayName", "avatarUrl")) {
            box.delete(k)
        }
        accessToken = null
        current = null
        Log.d(TAG, "[discord] logged out")
    }

    // ── Lifecycle ────────────────────────────────────────────────────────────

    fun onForeground() {
        foreground = true
        Log.d(TAG, "[discord] foreground")
        if (canRun) scope.launch { connectGateway() }
    }

    fun onPaused() {
        Log.d(TAG, "[discord] lifecycle paused — keeping gateway + presence")
    }

    fun onDetached() {
        foreground = false
        Log.d(TAG, "[discord] detached — clearing presence + disconnect")
        scope.launch { disconnectGateway() }
    }

    // ── Presence ─────────────────────────────────────────────────────────────

    val nameSrc: String
        get() = (box["nameSrc"] as? String) ?: "title"

    val detailsSrc: String
        get() = (box["detailsSrc"] as? String) ?: "episode"

    val stateSrc: String
        get() = (box["stateSrc"] as? String) ?: "app"

    val presenceStatus: String
        get() {
            val value = box["presenceStatus"] as? String
            return if (value != null && PRESENCE_STATUSES.contains(value)) value else "online"
        }

    val largeImageSrc: String
        get() = (box["largeImage"] as? String) ?: "poster"

    val smallImageSrc: String
        get() = (box["smallImage"] as? String) ?: "logo"

    val showPresenceButton: Boolean
        get() = (box["showButton"] as? Boolean) ?: true

    val presenceButtonLabel: String
        get() = (box["buttonLabel"] as? String) ?: ""

    val showWhenPaused: Boolean
        get() = (box["showPaused"] as? Boolean) ?: true

    val browsingShowsTitle: Boolean
        get() = (box["browsingTitle"] as? Boolean) ?: true

    suspend fun setPresencePref(key: String, value: Any) {
        if (key == "presenceStatus" && !PRESENCE_STATUSES.contains(value)) {
            throw IllegalArgumentException("Unknown Discord status: $value")
        }
        box.put(key, value)
        if (key == "presenceStatus" && canRun) queuePresenceSend()
    }

    suspend fun setWatching(
        title: String,
        episodeLabel: String? = null,
        posterUrl: String? = null,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        playing: Boolean = true,
        openUrl: String? = null,
    ) {
        if (!allowed) return
        if (!playing && !showWhenPaused) {
            clear()
            return
        }
        cancelScheduledClear()
        val rev = presenceRevision.incrementAndGet()
        val ts = discordPlaybackTimestamps(
            positionMs = positionMs,
            durationMs = durationMs,
            playing = playing,
        )
        val large = resolveLarge(posterUrl)
        val logo = appLogoKey()
        if (rev != presenceRevision.get() || !allowed) return

        val details = if (episodeLabel == null && detailsSrc == "episode") {
            null
        } else {
            discordSourceLine(
                detailsSrc,
                title = title,
                episode = episodeLabel,
                appText = DiscordConfig.APP_NAME,
            )
        }
        val buttonLabel = presenceButtonLabel.ifEmpty { "Open in Zangetsu" }
        current = DiscordActivity(
            name = discordSourceLine(
                nameSrc,
                title = title,
                episode = episodeLabel,
                appText = DiscordConfig.APP_NAME,
            ),
            type = 3,
            details = details,
            state = discordSourceLine(
                stateSrc,
                title = title,
                episode = episodeLabel,
                appText = "on ${DiscordConfig.APP_NAME}",
            ),
            largeImage = large,
            largeText = title,
            smallImage = if (smallImageSrc == "logo" && large != null) logo else null,
            smallText = "Watching on ${DiscordConfig.APP_NAME}",
            startMs = ts.startMs,
            endMs = ts.endMs,
            buttons = if (showPresenceButton && openUrl != null) {
                listOf(DiscordActivityButton(label = buttonLabel, url = openUrl))
            } else {
                emptyList()
            },
        )
        Log.d(
            TAG,
            "[discord] setWatching \"$title\" ${episodeLabel ?: ""} playing=$playing " +
                "pos=${positionMs / 1000}s dur=${durationMs / 1000}s " +
                "bar=${ts.startMs != null && ts.endMs != null}",
        )
        if (canRun) {
            queuePresenceSend()
        } else {
            Log.d(TAG, "[discord] setWatching held, not sent ($skipReason)")
        }
    }

    suspend fun setBrowsing(title: String? = null, posterUrl: String? = null) {
        if (!allowed) {
            Log.d(TAG, "[discord] setBrowsing skipped ($skipReason)")
            return
        }
        cancelScheduledClear()
        val rev = presenceRevision.incrementAndGet()
        val large = resolveLarge(posterUrl)
        val logo = appLogoKey()
        if (rev != presenceRevision.get() || !allowed) return

        current = DiscordActivity(
            name = DiscordConfig.APP_NAME,
            type = 0,
            details = if (browsingShowsTitle && title != null) "Looking at $title" else "Browsing",
            largeImage = large,
            largeText = title ?: DiscordConfig.APP_NAME,
            smallImage = if (smallImageSrc == "logo" && large != null) logo else null,
        )
        if (canRun) {
            queuePresenceSend()
        } else {
            Log.d(TAG, "[discord] setBrowsing held, not sent ($skipReason)")
        }
    }

    private fun queuePresenceSend() {
        presenceSendJob?.cancel()
        presenceSendJob = scope.launch {
            delay(400)
            if (canRun) gateway?.setPresence(current, status = presenceStatus)
        }
    }

    fun clear(delayMs: Long = 0L) {
        presenceRevision.incrementAndGet()
        clearJob?.cancel()
        if (delayMs <= 0L) {
            applyClear()
            return
        }
        Log.d(TAG, "[discord] clear scheduled in ${delayMs}ms")
        clearJob = scope.launch {
            delay(delayMs)
            applyClear()
        }
    }

    private fun cancelScheduledClear() {
        if (clearJob == null) return
        Log.d(TAG, "[discord] clear cancelled (new presence)")
        clearJob?.cancel()
        clearJob = null
    }

    private fun applyClear() {
        clearJob = null
        presenceSendJob?.cancel()
        presenceSendJob = null
        Log.d(TAG, "[discord] clear presence gateway=${gateway != null}")
        current = null
        gateway?.setPresence(null, status = presenceStatus)
    }

    // ── Internals ────────────────────────────────────────────────────────────

    private suspend fun connectGateway() {
        gateway?.let { gw ->
            Log.d(TAG, "[discord] already connected — re-push current=${current?.name}")
            presenceSendJob?.cancel()
            gw.setPresence(current, status = presenceStatus)
            return
        }
        val token = getValidAccessToken()
        if (token.isNullOrEmpty()) {
            Log.d(TAG, "[discord] connect skipped (no valid token)")
            return
        }
        Log.d(TAG, "[discord] connecting gateway")
        val gw = if (supportsNativeDiscordPresence) {
            DiscordSdkGateway(token, onAuthFailure = ::onAuthFailure)
        } else {
            DiscordGateway("Bearer $token", onAuthFailure = ::onAuthFailure, httpClient = httpClient)
        }
        gateway = gw
        gw.connect()
        gw.setPresence(current, status = presenceStatus)
    }

    private suspend fun onAuthFailure() {
        Log.d(TAG, "[discord] session rejected — refreshing")
        val token = refreshNow()
        if (token.isNullOrEmpty()) {
            Log.d(TAG, "[discord] refresh dead — logging out")
            logout()
            return
        }
        gateway?.updateToken("Bearer $token")
    }

    private suspend fun disconnectGateway() {
        presenceRevision.incrementAndGet()
        val g = gateway
        gateway = null
        if (g == null) return
        cancelScheduledClear()
        presenceSendJob?.cancel()
        presenceSendJob = null
        Log.d(TAG, "[discord] disconnect (flush clear first)")
        g.clearThenClose()
    }

    private suspend fun resolveLarge(posterUrl: String?): String? {
        val src = largeImageSrc
        if (src == "off") return null
        if (src == "logo" || posterUrl == null) return appLogoKey()
        return externalAsset(posterUrl) ?: appLogoKey()
    }

    private suspend fun appLogoKey(): String =
        externalAsset(DiscordConfig.APP_LOGO_URL) ?: DiscordConfig.APP_LOGO_URL

    private suspend fun externalAsset(url: String): String? = withContext(Dispatchers.IO) {
        if (supportsNativeDiscordPresence) return@withContext url
        assetCache[url]?.let { return@withContext it }
        val token = getValidAccessToken()
        if (token.isNullOrEmpty() || !DiscordConfig.configured) return@withContext null
        try {
            val payload = JSONObject().put("urls", JSONArray(listOf(url))).toString()
            val req = Request.Builder()
                .url("${DiscordConfig.API}/applications/${DiscordConfig.applicationId}/external-assets")
                .header("Authorization", "Bearer $token")
                .post(payload.toRequestBody(JSON_MEDIA))
                .build()
            val body = httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                res.body?.string().orEmpty()
            }
            val arr = JSONArray(body)
            val path = arr.optJSONObject(0)?.optString("external_asset_path").orEmpty()
            if (path.isEmpty()) return@withContext null
            val key = "mp:$path"
            assetCache[url] = key
            key
        } catch (t: Throwable) {
            Log.d(TAG, "[discord] external asset failed: ${t.message}")
            null
        }
    }

    companion object {
        private const val TAG = "DiscordRpc"
        const val BOX_NAME = "discord"
        const val PLAYER_EXIT_CLEAR_DELAY_MS = 2000L
        val PRESENCE_STATUSES: Set<String> = setOf("online", "idle", "dnd", "invisible")
        private const val PKCE_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) openBoxSafely(BOX_NAME)
        }
    }
}
