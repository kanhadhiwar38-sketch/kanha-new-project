/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/nuvio/nuvio_models.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

const val K_NUVIO_SOURCE_ID = "nuvio"

private val NUVIO_TARGET_REGEX = Regex("^(nuvio|nuvio_repo):([0-9a-f]{32})$")
private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
private val WHITESPACE_REGEX = Regex("\\s")
private val TRAILING_SLASHES_REGEX = Regex("/+$")

data class NuvioTargetRef(
    val scraperUid: String? = null,
    val repoKey: String? = null,
)

fun isNuvioId(id: String): Boolean = parseNuvioTarget(id) != null

private fun targetKey(value: String): String {
    val digest = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

fun nuvioScraperSourceId(uid: String): String = "nuvio:${targetKey(uid)}"

fun nuvioRepoSourceId(manifestUrl: String): String = "nuvio_repo:${targetKey(manifestUrl)}"

/** The scraper field carries a hashed UID. Resolve it against installed scrapers. */
fun parseNuvioTarget(id: String): NuvioTargetRef? {
    if (id == K_NUVIO_SOURCE_ID) return NuvioTargetRef()
    val match = NUVIO_TARGET_REGEX.matchEntire(id) ?: return null
    return if (match.groupValues[1] == "nuvio") {
        NuvioTargetRef(scraperUid = match.groupValues[2], repoKey = null)
    } else {
        NuvioTargetRef(scraperUid = null, repoKey = match.groupValues[2])
    }
}

class NuvioManifestException(
    override val message: String,
) : Exception(message) {
    override fun toString(): String = message
}

fun normalizeNuvioManifestUrl(raw: String): String {
    val input = raw.trim()
    if (input.isEmpty()) {
        throw NuvioManifestException("Enter a repository URL.")
    }
    val candidate = if (SCHEME_REGEX.containsMatchIn(input)) input else "https://$input"
    val uri = runCatching { URI(candidate) }.getOrNull()
    val scheme = uri?.scheme?.lowercase(Locale.ROOT)
    if (uri == null ||
        (scheme != "http" && scheme != "https") ||
        uri.host.isNullOrEmpty() ||
        !uri.userInfo.isNullOrEmpty() ||
        WHITESPACE_REGEX.containsMatchIn(input)
    ) {
        throw NuvioManifestException("Enter a valid HTTP or HTTPS repository URL.")
    }
    val path = (uri.path ?: "").replace(TRAILING_SLASHES_REGEX, "")
    val finalPath = if (path.endsWith("/manifest.json")) path else "$path/manifest.json"
    return URI(
        scheme,
        uri.userInfo,
        uri.host,
        uri.port,
        finalPath,
        uri.query,
        null,
    ).toString()
}

fun nuvioScraperUid(manifestUrl: String, scraperId: String): String =
    "${manifestUrl.lowercase(Locale.ROOT)}:$scraperId"

fun normalizeNuvioType(raw: String): String =
    movieOrTvType(raw) ?: throw IllegalArgumentException("Expected a movie or TV type.")

private fun movieOrTvType(raw: String): String? = when (raw.trim().lowercase(Locale.ROOT)) {
    "movie", "movies", "film" -> "movie"
    "series", "show", "shows", "tv" -> "tv"
    else -> null
}

data class NuvioScraperInfo(
    val id: String,
    val name: String,
    val version: String,
    val filename: String,
    val description: String? = null,
    val supportedTypes: List<String> = listOf("movie", "tv"),
    val enabled: Boolean = true,
    val hasSettings: Boolean = false,
    val logo: String? = null,
    val contentLanguage: List<String> = emptyList(),
    val supportedPlatforms: List<String>? = null,
    val disabledPlatforms: List<String>? = null,
) {
    fun supportsType(t: String): Boolean {
        val type = movieOrTvType(t) ?: return false
        return supportedTypes.any { raw -> movieOrTvType(raw) == type }
    }

    fun supportsPlatform(p: String): Boolean {
        val platform = p.lowercase(Locale.ROOT)
        fun matches(value: String): Boolean = value.lowercase(Locale.ROOT) == platform
        val allowed = supportedPlatforms?.any(::matches) ?: true
        val blocked = disabledPlatforms?.any(::matches) ?: false
        return allowed && !blocked
    }

    companion object {
        fun parse(raw: Any?): NuvioScraperInfo {
            val obj = raw as? JSONObject
                ?: throw NuvioManifestException("Each scraper must be an object.")
            return NuvioScraperInfo(
                id = requiredString(obj, "id"),
                name = requiredString(obj, "name"),
                version = requiredString(obj, "version"),
                filename = requiredString(obj, "filename"),
                description = optionalField<String>(obj, "description"),
                supportedTypes = stringList(obj, "supportedTypes") ?: listOf("movie", "tv"),
                enabled = optionalField<Boolean>(obj, "enabled") ?: true,
                hasSettings = optionalField<Boolean>(obj, "hasSettings") ?: false,
                logo = optionalField<String>(obj, "logo"),
                contentLanguage = stringList(obj, "contentLanguage") ?: emptyList(),
                supportedPlatforms = stringList(obj, "supportedPlatforms"),
                disabledPlatforms = stringList(obj, "disabledPlatforms"),
            )
        }
    }
}

data class NuvioManifest(
    val name: String,
    val version: String,
    val description: String? = null,
    val author: String? = null,
    val scrapers: List<NuvioScraperInfo>,
) {
    companion object {
        fun parse(json: String): NuvioManifest {
            val decoded = try {
                JSONTokener(json).nextValue()
            } catch (_: Throwable) {
                throw NuvioManifestException("Manifest contains invalid JSON.")
            }
            val obj = decoded as? JSONObject
                ?: throw NuvioManifestException("Manifest must be an object.")
            val scrapersArr = obj.opt("scrapers") as? org.json.JSONArray
            if (scrapersArr == null || scrapersArr.length() == 0) {
                throw NuvioManifestException("Manifest must contain scrapers.")
            }
            val validScrapers = ArrayList<NuvioScraperInfo>(scrapersArr.length())
            for (i in 0 until scrapersArr.length()) {
                try {
                    validScrapers.add(NuvioScraperInfo.parse(scrapersArr.opt(i)))
                } catch (_: NuvioManifestException) {
                    continue
                }
            }
            if (validScrapers.isEmpty()) {
                throw NuvioManifestException("Manifest has no valid scrapers.")
            }
            return NuvioManifest(
                name = requiredString(obj, "name"),
                version = requiredString(obj, "version"),
                description = optionalField<String>(obj, "description"),
                author = optionalField<String>(obj, "author"),
                scrapers = validScrapers.toList(),
            )
        }
    }
}

private inline fun <reified T> optionalField(obj: JSONObject, key: String): T? {
    if (!obj.has(key) || obj.isNull(key)) return null
    val value = obj.opt(key)
    return value as? T ?: throw NuvioManifestException("Invalid manifest field \"$key\".")
}

private fun requiredString(obj: JSONObject, key: String): String {
    val value = optionalField<String>(obj, key)?.trim()
    if (value.isNullOrEmpty()) {
        throw NuvioManifestException("Missing manifest field \"$key\".")
    }
    return value
}

private fun stringList(obj: JSONObject, key: String): List<String>? {
    if (!obj.has(key) || obj.isNull(key)) return null
    val arr = obj.opt(key) as? org.json.JSONArray
        ?: throw NuvioManifestException("Invalid manifest field \"$key\".")
    val out = ArrayList<String>(arr.length())
    for (i in 0 until arr.length()) {
        val v = arr.opt(i)
        if (v !is String) {
            throw NuvioManifestException("Invalid manifest field \"$key\".")
        }
        out.add(v)
    }
    return out.toList()
}

data class NuvioQuery(
    val tmdbId: String,
    val mediaType: String,
    val season: Int? = null,
    val episode: Int? = null,
)

data class NuvioSubtitle(
    val url: String,
    val language: String,
    val name: String? = null,
)

data class NuvioStream(
    val url: String,
    val title: String,
    val quality: String? = null,
    val size: String? = null,
    val language: String? = null,
    val provider: String? = null,
    val headers: Map<String, String>? = null,
    val subtitles: List<NuvioSubtitle> = emptyList(),
)
