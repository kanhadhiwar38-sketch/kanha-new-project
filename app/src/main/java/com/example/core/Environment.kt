/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/environment.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core

import com.example.BuildConfig

/**
 * Public compile-time application settings & environment endpoints mirroring
 * `lib/core/environment.dart`.
 *
 * Client keys/secrets (tracker OAuth IDs, Supabase anon key) are injected via
 * [BuildConfig] (`.env` / AI Studio Secrets panel) and never hardcoded in
 * source files.
 */
object Environment {
    const val VPS_AUTH_URL: String = "https://sb.zangetsu.online"

    val vpsAuthAnonKey: String
        get() = cleanSecret(BuildConfig.SUPABASE_ANON_KEY, "MY_SUPABASE_ANON_KEY")

    // Public Auth configuration.
    val supabaseUrl: String
        get() = VPS_AUTH_URL

    val supabaseAnonKey: String
        get() = vpsAuthAnonKey

    // Keep saved sessions when the auth host changes.
    const val SUPABASE_SESSION_STORAGE_KEY: String = "sb-eogwzrlfoercfwcfwlmv-auth-token"

    // Supabase issues auth tokens; all app cloud-data sync uses the VPS.
    const val VPS_SYNC_URL: String = "https://sync.zangetsu.online"

    /** Password-reset landing page. */
    const val PASSWORD_RESET_URL: String = "https://zangetsu.online/"

    /** Base of the Zangetsu website (landing + reset + the share "open" page). */
    const val SITE_BASE_URL: String = "https://zangetsu.online"

    /**
     * Share links point here. The page opens the app if installed (via
     * [OPEN_LINK_SCHEME]), otherwise offers the download.
     */
    const val SITE_OPEN_URL: String = "$SITE_BASE_URL/open/"

    /**
     * TV pairing page on the website. Used when someone opens a shared/https
     * pair link in a browser; the page can hand off to the app via
     * `zangetsu://pair`.
     */
    const val SITE_PAIR_URL: String = "$SITE_BASE_URL/pair/"

    const val TRACKER_REDIRECT_SCHEME: String = "zangetsu"

    /**
     * The "open" page redirects to `zangetsu://open?...`; an installed app
     * catches it via the Android manifest intent-filter.
     */
    const val OPEN_LINK_SCHEME: String = TRACKER_REDIRECT_SCHEME // "zangetsu"
    const val OPEN_LINK_HOST: String = "open"
    const val PAIR_LINK_HOST: String = "pair"

    // Provisioned backend ids.
    const val DATABASE_ID: String = "main"
    const val MYLIST_COLLECTION_ID: String = "mylist"
    const val HISTORY_COLLECTION_ID: String = "history"
    const val WATCH_ROOMS_COLLECTION_ID: String = "watch_rooms"
    const val ROOM_PARTICIPANTS_COLLECTION_ID: String = "room_participants"
    const val ROOM_MESSAGES_COLLECTION_ID: String = "room_messages"
    const val AVATARS_BUCKET_ID: String = "avatars"
    const val BACKUPS_COLLECTION_ID: String = "backups"

    // ── Tracker OAuth ────────────────────────────────────────────────────────

    // AniList — implicit grant (token in URL fragment, 1-year, no secret).
    val anilistClientId: String
        get() = cleanSecret(BuildConfig.ANILIST_CLIENT_ID, "MY_ANILIST_CLIENT_ID")
    const val ANILIST_REDIRECT_HOST: String = "anilist-auth"
    const val ANILIST_REDIRECT_URI: String = "$TRACKER_REDIRECT_SCHEME://$ANILIST_REDIRECT_HOST"

    // MyAnimeList — OAuth2 PKCE (plain), no client secret.
    val malClientId: String
        get() = cleanSecret(BuildConfig.MAL_CLIENT_ID, "MY_MAL_CLIENT_ID")
    const val MAL_REDIRECT_HOST: String = "mal-auth"
    const val MAL_REDIRECT_URI: String = "$TRACKER_REDIRECT_SCHEME://$MAL_REDIRECT_HOST"

    // Simkl conventions + OAuth2 authorization-code.
    const val SIMKL_APP_NAME: String = "zangetsu"
    const val SIMKL_API_HOST: String = "api.simkl.com"
    const val SIMKL_DATA_HOST: String = "data.simkl.in"
    // Dart parity (environment.dart): embedded id, BuildConfig overrides.
    private const val EMBEDDED_SIMKL_CLIENT_ID = "8b847b09206ccdb0b3de4cc1293d6dd7d355821f5c179c57315da8ba9030eb53"
    val simklClientId: String
        get() = cleanSecret(BuildConfig.SIMKL_CLIENT_ID, "MY_SIMKL_CLIENT_ID")
            .ifEmpty { EMBEDDED_SIMKL_CLIENT_ID }
    val simklClientSecret: String
        get() = cleanSecret(BuildConfig.SIMKL_CLIENT_SECRET, "MY_SIMKL_CLIENT_SECRET")
    const val SIMKL_REDIRECT_HOST: String = "simkl-auth"
    const val SIMKL_REDIRECT_URI: String = "$TRACKER_REDIRECT_SCHEME://$SIMKL_REDIRECT_HOST"

    // ── MangaBaka ────────────────────────────────────────────────────────────

    val mangabakaClientId: String
        get() = cleanSecret(BuildConfig.MANGABAKA_CLIENT_ID, "MY_MANGABAKA_CLIENT_ID")
    const val MANGABAKA_REDIRECT_HOST: String = "mangabaka-auth"
    const val MANGABAKA_REDIRECT_URI: String = "$TRACKER_REDIRECT_SCHEME://$MANGABAKA_REDIRECT_HOST"
    const val MANGABAKA_AUTHORIZE_URL: String = "https://mangabaka.org/auth/oauth2/authorize"
    const val MANGABAKA_TOKEN_URL: String = "https://mangabaka.org/auth/oauth2/token"
    const val MANGABAKA_REVOKE_URL: String = "https://mangabaka.org/auth/oauth2/revoke"
    const val MANGABAKA_API: String = "https://api.mangabaka.org"
    const val MANGABAKA_SCOPES: String = "openid profile library.read library.write offline_access"

    // Back-compat alias.
    const val ANILIST_REDIRECT_SCHEME: String = TRACKER_REDIRECT_SCHEME

    private fun cleanSecret(raw: String, placeholder: String): String {
        val trimmed = raw.trim()
        return if (trimmed == placeholder) "" else trimmed
    }
}
