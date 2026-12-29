/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/search_scope.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

/**
 * Which index a search runs against.
 *
 * This is a scope, not a mode: it changes what the Search screen queries and
 * nothing else. It never touches the active source or what fills Home.
 */
enum class SearchScope {
    /** The metadata catalogue (AniList / TMDB). Results are `zm://` items. */
    LIBRARY,

    /** The user's installed sources — the app's original search. */
    SOURCES,
}
