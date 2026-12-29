/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/discord/discord_auth.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.discord

import android.net.Uri
import okio.ByteString.Companion.toByteString
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Exact Kotlin port of `DiscordAuth` from
 * `lib/core/discord/discord_auth.dart`.
 *
 * Pure Discord OAuth helpers (PKCE S256, no client secret).
 */
object DiscordAuth {
    const val AUTHORIZE_ENDPOINT = "https://discord.com/oauth2/authorize"
    const val TOKEN_ENDPOINT = "https://discord.com/api/oauth2/token"
    const val ME_ENDPOINT = "https://discord.com/api/v10/users/@me"
    const val SCOPES = "identify sdk.social_layer_presence"

    fun redirectUri(applicationId: String): String =
        "discord-$applicationId:/authorize/callback"

    fun nativeAuthorizeUri(browserUri: Uri): Uri =
        browserUri.buildUpon().scheme("discord").authority("action").build()

    fun isCallback(uri: Uri, applicationId: String): Boolean {
        if (applicationId.isEmpty()) return false
        return uri.scheme == "discord-$applicationId" &&
            uri.authority.isNullOrEmpty() &&
            uri.path == "/authorize/callback"
    }

    /** S256 code challenge for [verifier] (RFC 7636: base64url(sha256), no pad). */
    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.UTF_8))
        return digest.toByteString().base64Url().replace("=", "")
    }

    fun authorizeUri(
        applicationId: String,
        state: String,
        challenge: String,
    ): Uri {
        val redirectEnc = URLEncoder.encode(redirectUri(applicationId), "UTF-8")
        val scopesEnc = URLEncoder.encode(SCOPES, "UTF-8")
        return Uri.parse(
            "$AUTHORIZE_ENDPOINT?response_type=code" +
                "&client_id=$applicationId" +
                "&redirect_uri=$redirectEnc" +
                "&scope=$scopesEnc" +
                "&state=$state" +
                "&code_challenge=$challenge" +
                "&code_challenge_method=S256",
        )
    }

    /** Avatar URL for a `/users/@me` payload (`a_`-prefixed hashes animate). */
    fun avatarUrl(userId: String, hash: String?): String? {
        if (userId.isEmpty() || hash.isNullOrEmpty()) return null
        val ext = if (hash.startsWith("a_")) "gif" else "png"
        return "https://cdn.discordapp.com/avatars/$userId/$hash.$ext?size=256"
    }
}
