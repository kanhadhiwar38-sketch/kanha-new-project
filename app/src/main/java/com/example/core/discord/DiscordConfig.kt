/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/discord/discord_config.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.discord

import com.example.BuildConfig

/**
 * Exact Kotlin port of `DiscordConfig` from
 * `lib/core/discord/discord_config.dart`.
 *
 * Reads `DISCORD_APPLICATION_ID` from [BuildConfig] (configured via `.env` /
 * AI Studio Secrets panel) without hardcoding credentials in source.
 */
object DiscordConfig {
    private const val PLACEHOLDER_APP_ID = "MY_DISCORD_APPLICATION_ID"

    val applicationId: String
        get() = BuildConfig.DISCORD_APPLICATION_ID
            .trim()
            .takeIf { it.isNotEmpty() && it != PLACEHOLDER_APP_ID }
            .orEmpty()

    /** Rich-Presence art-asset key for a named portal upload (optional). */
    const val APP_LOGO_ASSET = "logo"

    /** Public square app icon Discord can proxy (same file as the launcher). */
    const val APP_LOGO_URL =
        "https://cdn.jsdelivr.net/gh/Spyou/Zangetsu@main/assets/icon/app_icon.png"

    const val APP_NAME = "Zangetsu"

    /** Discord API base (v10). */
    const val API = "https://discord.com/api/v10"

    const val GATEWAY_URL = "wss://gateway.discord.gg/?v=10&encoding=json"

    /** True once a real Application ID has been set. */
    val configured: Boolean
        get() = applicationId.length >= 17 && applicationId != "0"
}
