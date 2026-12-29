/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/anilist/anilist_graphql.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.anilist

/**
 * Shared AniList GraphQL transport details.
 *
 * AniList 403s the app-wide User-Agent (`WATCH_APP`) and anonymous calls that
 * lack browser-like Origin/Referer — while GraphiQL works in a browser. Every
 * client hitting `graphql.anilist.co` sends these headers.
 */
object AniListGraphql {
    const val HOST = "graphql.anilist.co"
    const val ENDPOINT = "https://$HOST"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    val headers: Map<String, String> = linkedMapOf(
        "Content-Type" to "application/json",
        "Accept" to "application/json",
        "User-Agent" to USER_AGENT,
        "Origin" to "https://anilist.co",
        "Referer" to "https://anilist.co/",
    )
}
