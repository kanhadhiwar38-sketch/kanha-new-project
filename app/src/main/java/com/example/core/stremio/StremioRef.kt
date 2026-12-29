/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_ref.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.nuvio.NuvioStremioRef
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

const val K_STREMIO_SOURCE_ID = "stremio"
private const val REF_VERSION = 1

private val IMDB_VERIFIED_REGEX = Regex("^tt\\d+$")
private val EXTERNAL_VERIFIED_REGEX = Regex("^(tmdb|kitsu|mal):\\d+$")

/**
 * A Stremio title reference that can live in a URL, My List row, or history
 * entry. It carries no credentials: the configured addon URL stays in secure
 * storage.
 */
data class StremioRef(
    val installationId: String,
    override val type: String,
    override val itemId: String,
    override val videoId: String? = null,
) : NuvioStremioRef {

    /**
     * The id sent to the addon's stream endpoint: the selected video when one
     * is chosen, otherwise the metadata id.
     */
    val requestId: String
        get() = videoId ?: itemId

    fun withVideo(video: String?): StremioRef = copy(videoId = video)

    fun encode(): String {
        val params = buildList {
            add("v=$REF_VERSION")
            add("i=${enc(installationId)}")
            add("t=${enc(type)}")
            add("m=${enc(itemId)}")
            if (!videoId.isNullOrEmpty()) add("e=${enc(videoId)}")
        }
        return "stremio://ref?${params.joinToString("&")}"
    }

    companion object {
        private fun enc(value: String): String =
            URLEncoder.encode(value, Charsets.UTF_8.name())

        private fun parseQuery(query: String?): Map<String, String> {
            if (query.isNullOrEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                val rawKey = if (eq < 0) pair else pair.substring(0, eq)
                val rawVal = if (eq < 0) "" else pair.substring(eq + 1)
                val k = URLDecoder.decode(rawKey, Charsets.UTF_8.name())
                val v = URLDecoder.decode(rawVal, Charsets.UTF_8.name())
                out[k] = v
            }
            return out
        }

        fun parse(url: String): StremioRef {
            val uri = runCatching { URI(url) }.getOrNull()
            if (uri == null || uri.scheme != "stremio" || uri.host != "ref") {
                throw IllegalArgumentException("not a Stremio reference")
            }
            val params = parseQuery(uri.rawQuery)
            if (params["v"] != "$REF_VERSION") {
                throw IllegalArgumentException("unsupported Stremio reference version")
            }
            val installationId = params["i"]
            val type = params["t"]
            val itemId = params["m"]
            if (installationId.isNullOrEmpty() ||
                type.isNullOrEmpty() ||
                itemId.isNullOrEmpty()
            ) {
                throw IllegalArgumentException("incomplete Stremio reference")
            }
            val video = params["e"]
            return StremioRef(
                installationId = installationId,
                type = type,
                itemId = itemId,
                videoId = if (video.isNullOrEmpty()) null else video,
            )
        }

        fun isRef(url: String): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            return uri.scheme == "stremio" && uri.host == "ref"
        }
    }
}

/**
 * An id family the addon protocol can carry across addons (`tt123`, `tmdb:1`,
 * `kitsu:2`, `mal:3`). Everything else is addon-local.
 */
fun isVerifiedStremioId(id: String): Boolean =
    IMDB_VERIFIED_REGEX.matches(id) || EXTERNAL_VERIFIED_REGEX.matches(id)

/**
 * Saved identity: type + verified id so the same title from two addons is one
 * list row, while a movie and a series can never collide.
 */
fun stremioMediaId(
    type: String,
    itemId: String,
    installationId: String,
): String {
    val base = if (isVerifiedStremioId(itemId)) itemId else "$installationId:$itemId"
    return "$type:$base"
}

/**
 * Saved episode identity. Verified titles merge across addons; custom ids stay
 * scoped to their installation.
 */
fun stremioEpisodeId(
    itemId: String,
    videoId: String,
    installationId: String,
): String = if (isVerifiedStremioId(itemId)) videoId else "$installationId:$videoId"

fun isStremioMovieType(type: String): Boolean {
    val lower = type.lowercase(Locale.ROOT)
    return lower.startsWith("movie") || lower.startsWith("film")
}

/**
 * Live TV / channel types: played straight from the meta id
 * (`stream/tv/{id}`), never through an episode/video id.
 */
fun isStremioChannelType(type: String): Boolean {
    val lower = type.lowercase(Locale.ROOT)
    return lower == "tv" ||
        lower.startsWith("tv:") ||
        lower.startsWith("channel") ||
        lower == "live"
}
