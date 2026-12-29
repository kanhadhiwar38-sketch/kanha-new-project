/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/person.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/** Where a person page's data comes from (and which query to run). */
enum class PersonSource {
    ANILIST_CHARACTER,
    ANILIST_STAFF,
    TMDB,
}

/**
 * Exact Kotlin port of `PersonRef` from `lib/core/models/person.dart`.
 *
 * A tappable reference to a person page — an anime character or voice
 * actor/staff (AniList), or a movie/TV person (TMDB). Runtime-only.
 */
data class PersonRef(
    val id: Int,
    val source: PersonSource,
    /** Shown as the page title while the full profile loads. */
    val name: String,
    /** Shown as the hero image while the full profile loads. */
    val photo: String? = null,
) : CastPersonRef

/**
 * A fully-loaded person profile shown on the person page.
 */
data class PersonProfile(
    val name: String,
    val nativeName: String? = null,
    val photo: String? = null,
    /** Bio / description. May carry light HTML/markdown from AniList. */
    val description: String? = null,
    /** Small line under the name, e.g. "Voice Actor" / "Acting". */
    val subtitle: String? = null,
    /** Media this person appears in / worked on. */
    val works: List<PersonWork> = emptyList(),
    /** Linked people (e.g. a character's voice actors) shown as tappable chips. */
    val related: List<PersonRef> = emptyList(),
)

/**
 * One media entry on a person page (a role / appearance).
 */
data class PersonWork(
    val title: String,
    /** Romaji title (AniList works) for Romaji-indexed sources. */
    val romaji: String? = null,
    val cover: String? = null,
    /** e.g. the character voiced, the job, or the role. */
    val subtitle: String? = null,
    /** MAL id in the catalogue named by [isReading]. */
    val malId: Int? = null,
    /** AniList media id for entries without a MAL id. */
    val anilistId: Int? = null,
    /** TMDB id for opening the exact movie or series page. */
    val tmdbId: Int? = null,
    /** True when [tmdbId] is a TV series rather than a film. */
    val tmdbIsTv: Boolean = false,
    /** True for a manga or light novel (cannot open on a video source). */
    val isReading: Boolean = false,
)
