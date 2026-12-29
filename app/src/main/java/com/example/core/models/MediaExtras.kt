/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/media_extras.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Temporary bridge contract for `PersonRef` (migrated shortly in `person.dart`).
 */
interface CastPersonRef

/**
 * Exact Kotlin port of `CastMember` from `lib/core/models/media_extras.dart`.
 *
 * One cast/crew entry shown in the Detail screen's Cast tab. Fetched at runtime
 * from a metadata API (AniList for anime, TMDB for movie/TV) — never persisted.
 */
data class CastMember(
    /** The person (actor / voice actor) or, for anime, the character. */
    val name: String,
    /** Secondary line — the character played, the voice actor, or a job title. */
    val role: String? = null,
    /** Headshot / portrait URL, when the source provides one. */
    val photo: String? = null,
    /**
     * Link to the person page behind [name] — character (anime) or actor
     * (movie/TV). `null` for source-supplied cast without an id.
     */
    val person: PersonRef? = null,
) : MediaCastMemberRef

/**
 * Exact Kotlin port of `MediaRelation` from `lib/core/models/media_extras.dart`.
 *
 * A related title (sequel, prequel, side story, recommendation) shown in the
 * Detail screen's Relations tab. Runtime-only — not persisted.
 */
data class MediaRelation(
    val title: String,
    /** Romaji title (anime) for matching sources indexed by Romaji. */
    val romaji: String? = null,
    val cover: String? = null,
    /** Human label for the link, e.g. "Sequel", "Side Story", "Recommended". */
    val relation: String? = null,
    /** MAL id in the catalogue named by [isReading]. */
    val malId: Int? = null,
    /** AniList id for entries carrying no MAL id (e.g. Korean/Chinese titles). */
    val anilistId: Int? = null,
    val tmdbId: Int? = null,
    val tmdbIsTv: Boolean = false,
    /** True when this points at a MANGA or NOVEL rather than video content. */
    val isReading: Boolean = false,
) : MediaRelationRef
