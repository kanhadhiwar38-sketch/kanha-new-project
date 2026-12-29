/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/media_detail.dart & media_detail.g.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

import com.squareup.moshi.JsonClass

/**
 * Temporary bridge contracts removed as files land:
 * - `CastMember` & `MediaRelation` wired directly from `MediaExtras.kt`
 * - `ProviderType` wired directly from `ProviderInfo.kt`
 */
interface MediaCastMemberRef
interface MediaRelationRef

enum class MediaStatus(val wireValue: String) {
    ONGOING("ongoing"),
    COMPLETED("completed"),
    HIATUS("hiatus"),
    CANCELLED("cancelled"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun fromWire(value: String?): MediaStatus =
            entries.firstOrNull { it.wireValue == value } ?: UNKNOWN
    }
}

/**
 * One AniList tag: a descriptor with how strongly voters think it applies.
 */
@JsonClass(generateAdapter = true)
data class MediaTag(
    val name: String,
    /** 0–100: how many voters agree it applies. */
    val rank: Int? = null,
    /** Spoils the plot; kept so UI can hide it behind a tap. */
    val isSpoiler: Boolean = false,
) {
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "name" to name,
        "rank" to rank,
        "isSpoiler" to isSpoiler,
    )

    companion object {
        fun fromJson(json: Map<String, Any?>): MediaTag = MediaTag(
            name = json["name"] as String,
            rank = (json["rank"] as? Number)?.toInt(),
            isSpoiler = json["isSpoiler"] as? Boolean ?: false,
        )
    }
}

/**
 * Exact Kotlin port of `lib/core/models/media_detail.dart` & `media_detail.g.dart`.
 *
 * Full series detail. Dates ([airingAt], [startDate], [endDate]) are stored as
 * ISO-8601 strings matching `media_detail.g.dart` wire format and supporting
 * `minSdk = 24` without requiring core-library desugaring.
 */
@JsonClass(generateAdapter = true)
data class MediaDetail(
    val id: String,
    val title: String,
    val englishTitle: String? = null,
    val cover: String? = null,
    val coverHeaders: Map<String, String>? = null,
    /** Wide 16:9 art (AniList `bannerImage` / TMDB `backdrop_path`) for detail hero. */
    val banner: String? = null,
    val url: String,
    val description: String? = null,
    val status: MediaStatus = MediaStatus.UNKNOWN,
    val genres: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    /** Cast names exposed directly by sources (e.g. NetMirror). */
    val cast: List<String> = emptyList(),
    /** Release year, when provided by the source. */
    val year: String? = null,
    val type: ProviderType,
    val sourceId: String,
    val subCount: Int? = null,
    val dubCount: Int? = null,
    /** MyAnimeList id for AniList/MAL/Simkl tracker sync. */
    val malId: Int? = null,
    /** TMDB id for movies/series; [tmdbIsTv] selects movie vs tv namespace. */
    val tmdbId: Int? = null,
    val tmdbIsTv: Boolean = false,
    /** IMDb id (e.g. `tt1234567`) for Simkl tracking fallback. */
    val imdbId: String? = null,
    /** Rich cast supplied directly by source (runtime-only, not serialized). */
    @Transient val castMembers: List<CastMember> = emptyList(),
    /** Related titles supplied directly by source (runtime-only, not serialized). */
    @Transient val relations: List<MediaRelation> = emptyList(),
    // ── Metadata extras ─────────────────────────────────────────────────────
    /** Average score out of 100. */
    val score: Int? = null,
    /** TV / Movie / OVA / ONA / Special / Manga / Novel. */
    val format: String? = null,
    /** Minutes per episode. */
    val durationMins: Int? = null,
    /** ISO-8601 timestamp when [nextEpisode] airs. */
    val airingAt: String? = null,
    val nextEpisode: Int? = null,
    /** AniList tags, most relevant first. */
    val tags: List<MediaTag> = emptyList(),
    /** ISO-8601 start date. */
    val startDate: String? = null,
    /** ISO-8601 end date. */
    val endDate: String? = null,
    /** Adaptation source (Manga, Light novel, Original, Game). */
    val sourceMaterial: String? = null,
    /** ISO country code separating anime / donghua / aeni. */
    val country: String? = null,
    val popularity: Int? = null,
    val favourites: Int? = null,
    val nativeTitle: String? = null,
    val synonyms: List<String> = emptyList(),
    val isAdult: Boolean = false,
    /** Stremio `behaviorHints.hasScheduledVideos` — episodes exist but unreleased. */
    val hasScheduledVideos: Boolean = false,
    /** Live channel or event (CloudStream `LiveStreamLoadResponse`). Runtime-only. */
    @Transient val isLive: Boolean = false,
) {
    /**
     * Wire-compatible JSON map matching `media_detail.g.dart` `_$MediaDetailToJson`.
     * Excludes runtime-only fields ([castMembers], [relations], [isLive]).
     */
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "title" to title,
        "englishTitle" to englishTitle,
        "cover" to cover,
        "coverHeaders" to coverHeaders,
        "banner" to banner,
        "url" to url,
        "description" to description,
        "status" to status.wireValue,
        "genres" to genres,
        "studios" to studios,
        "episodes" to episodes.map { it.toJson() },
        "cast" to cast,
        "year" to year,
        "type" to type.wireValue,
        "sourceId" to sourceId,
        "subCount" to subCount,
        "dubCount" to dubCount,
        "malId" to malId,
        "tmdbId" to tmdbId,
        "tmdbIsTv" to tmdbIsTv,
        "imdbId" to imdbId,
        "score" to score,
        "format" to format,
        "durationMins" to durationMins,
        "airingAt" to airingAt,
        "nextEpisode" to nextEpisode,
        "tags" to tags.map { it.toJson() },
        "startDate" to startDate,
        "endDate" to endDate,
        "sourceMaterial" to sourceMaterial,
        "country" to country,
        "popularity" to popularity,
        "favourites" to favourites,
        "nativeTitle" to nativeTitle,
        "synonyms" to synonyms,
        "isAdult" to isAdult,
        "hasScheduledVideos" to hasScheduledVideos,
    )

    companion object {
        /** Wire-compatible parser matching `media_detail.g.dart` `_$MediaDetailFromJson`. */
        @Suppress("UNCHECKED_CAST")
        fun fromJson(json: Map<String, Any?>): MediaDetail {
            val coverHeadersMap = (json["coverHeaders"] as? Map<*, *>)
                ?.entries
                ?.associate { (k, v) -> k as String to v as String }
            val episodesList = (json["episodes"] as? List<*>)
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(Episode::fromJson) }
                ?: emptyList()
            val tagsList = (json["tags"] as? List<*>)
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(MediaTag::fromJson) }
                ?: emptyList()
            return MediaDetail(
                id = json["id"] as String,
                title = json["title"] as String,
                englishTitle = json["englishTitle"] as? String,
                cover = json["cover"] as? String,
                coverHeaders = coverHeadersMap,
                banner = json["banner"] as? String,
                url = json["url"] as String,
                description = json["description"] as? String,
                status = MediaStatus.fromWire(json["status"] as? String),
                genres = (json["genres"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                studios = (json["studios"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                episodes = episodesList,
                cast = (json["cast"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                year = json["year"] as? String,
                type = ProviderType.fromWire(json["type"] as? String),
                sourceId = json["sourceId"] as String,
                subCount = (json["subCount"] as? Number)?.toInt(),
                dubCount = (json["dubCount"] as? Number)?.toInt(),
                malId = (json["malId"] as? Number)?.toInt(),
                tmdbId = (json["tmdbId"] as? Number)?.toInt(),
                tmdbIsTv = json["tmdbIsTv"] as? Boolean ?: false,
                imdbId = json["imdbId"] as? String,
                score = (json["score"] as? Number)?.toInt(),
                format = json["format"] as? String,
                durationMins = (json["durationMins"] as? Number)?.toInt(),
                airingAt = json["airingAt"] as? String,
                nextEpisode = (json["nextEpisode"] as? Number)?.toInt(),
                tags = tagsList,
                startDate = json["startDate"] as? String,
                endDate = json["endDate"] as? String,
                sourceMaterial = json["sourceMaterial"] as? String,
                country = json["country"] as? String,
                popularity = (json["popularity"] as? Number)?.toInt(),
                favourites = (json["favourites"] as? Number)?.toInt(),
                nativeTitle = json["nativeTitle"] as? String,
                synonyms = (json["synonyms"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                isAdult = json["isAdult"] as? Boolean ?: false,
                hasScheduledVideos = json["hasScheduledVideos"] as? Boolean ?: false,
            )
        }
    }
}

/**
 * Detail-screen film check matching `extension MediaDetailFilm on MediaDetail`
 * in `lib/core/models/film.dart`.
 */
val MediaDetail.isFilm: Boolean
    get() = type != ProviderType.MANGA &&
        type != ProviderType.NOVEL &&
        isFilmContent(
            episodes = episodes,
            showTitle = title,
            format = format,
            tmdbId = tmdbId,
            tmdbIsTv = tmdbIsTv,
            zmUrl = url,
        )
