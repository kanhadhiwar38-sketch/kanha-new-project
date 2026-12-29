/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/poster_source/custom_poster_url_resolver.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.poster_source

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** All identifiers extracted from a title for custom poster URL substitution. */
data class CustomPosterIds(
    val id: String,
    val imdbId: String? = null,
    val tmdbId: String? = null,
    val tvdbId: String? = null,
    val kitsuId: String? = null,
    val anilistId: String? = null,
    val malId: String? = null,
    val anidbId: String? = null,
)

private data class PosterToken(
    val start: Int,
    val end: Int,
    val optional: Boolean,
    val keys: List<String>,
)

private data class PreparedPosterPattern(
    val decoded: String,
    val tokens: List<PosterToken>,
    val rpdb: Boolean,
)

/**
 * Resolves custom poster URL patterns by replacing placeholders with the
 * identifiers a title actually carries.
 *
 * Supported placeholders:
 * - Native / universal: `{id}`, `{id_type}`, `{typed_id}`, `{type}`, `{shape}`
 * - Per-service: `{imdb_id}`, `{tmdb_id}`, `{tvdb_id}`, `{kitsu_id}`,
 *   `{anilist_id}`, `{mal_id}`, `{anidb_id}`
 *
 * Supports optional form (`{imdb_id?}`), pipe fallbacks (`{imdb_id|tmdb_id}`),
 * percent-encoded braces/pipes (`%7B`, `%7D`, `%7C`), and RPDB-family host
 * cross-namespace fallbacks (`imdb` ↔ `tmdb` ↔ `tvdb`).
 */
object CustomPosterUrlResolver {
    val knownPlaceholders: Set<String> = setOf(
        "id",
        "id_type",
        "typed_id",
        "type",
        "shape",
        "imdb_id",
        "tmdb_id",
        "tvdb_id",
        "kitsu_id",
        "anilist_id",
        "mal_id",
        "anidb_id",
    )

    private val rpdbDomains: List<String> = listOf(
        "ratingposterdb.com",
        "aioratings.com",
        "top-posters.com",
        "btttr.cc",
    )

    private val digitsOnlyRegex = Regex("^\\d+$")
    private val whitespaceRegex = Regex("\\s")
    private val pctOpenRegex = Regex("%7B", RegexOption.IGNORE_CASE)
    private val pctCloseRegex = Regex("%7D", RegexOption.IGNORE_CASE)
    private val pctPipeRegex = Regex("%7C", RegexOption.IGNORE_CASE)

    private val cacheLock = Any()
    private val preparedCache = HashMap<String, PreparedPosterPattern>()

    /** All ids extracted from a title. */
    fun extractIds(
        metaId: String,
        explicitImdbId: String? = null,
        explicitTmdbId: String? = null,
        explicitTvdbId: String? = null,
        explicitKitsuId: String? = null,
        explicitAnilistId: String? = null,
        explicitMalId: String? = null,
        explicitAnidbId: String? = null,
    ): CustomPosterIds {
        var imdbId: String? = null
        var tmdbId: String? = null
        var tvdbId: String? = null
        var kitsuId: String? = null
        var anilistId: String? = null
        var malId: String? = null
        var anidbId: String? = null

        val id = metaId.trim()
        when {
            id.startsWith("tt") -> imdbId = id
            id.startsWith("tmdb:") -> tmdbId = stripKindPrefix(id.substring(5))
            id.startsWith("tvdb:") -> tvdbId = id.substring(5)
            id.startsWith("kitsu:") -> kitsuId = id.substring(6)
            id.startsWith("anilist:") -> anilistId = id.substring(8)
            id.startsWith("al:") -> anilistId = id.substring(3)
            id.startsWith("mal:") -> malId = id.substring(4)
            id.startsWith("anidb:") -> anidbId = id.substring(6)
            id.startsWith("movie:") || id.startsWith("series:") -> {
                val raw = id.substring(id.indexOf(':') + 1)
                if (raw.startsWith("tt")) imdbId = raw
            }
            id.startsWith("tracker:") -> {
                val parts = id.split(':')
                // Exactly three parts: manga ids (`tracker:anilist:manga:123`)
                // number separately from anime and must not be treated as anime.
                if (parts.size == 3 && digitsOnlyRegex.matches(parts.last())) {
                    when (parts[1]) {
                        "anilist" -> anilistId = parts.last()
                        "mal" -> malId = parts.last()
                    }
                }
            }
        }

        if (notBlank(explicitImdbId)) imdbId = explicitImdbId!!.trim()
        if (notBlank(explicitTmdbId)) tmdbId = explicitTmdbId!!.trim()
        if (notBlank(explicitTvdbId)) tvdbId = explicitTvdbId!!.trim()
        if (notBlank(explicitKitsuId)) kitsuId = explicitKitsuId!!.trim()
        if (notBlank(explicitAnilistId)) anilistId = explicitAnilistId!!.trim()
        if (notBlank(explicitMalId)) malId = explicitMalId!!.trim()
        if (notBlank(explicitAnidbId)) anidbId = explicitAnidbId!!.trim()

        // Replace internal `tracker:` storage ids with the first canonical id.
        var resolvedId = metaId
        if (id.startsWith("tracker:")) {
            resolvedId = when {
                notBlank(imdbId) -> imdbId!!.trim()
                notBlank(tmdbId) -> "tmdb:${tmdbId!!.trim()}"
                notBlank(tvdbId) -> "tvdb:${tvdbId!!.trim()}"
                notBlank(anilistId) -> "anilist:${anilistId!!.trim()}"
                notBlank(malId) -> "mal:${malId!!.trim()}"
                notBlank(kitsuId) -> "kitsu:${kitsuId!!.trim()}"
                notBlank(anidbId) -> "anidb:${anidbId!!.trim()}"
                else -> ""
            }
        }

        return CustomPosterIds(
            id = resolvedId,
            imdbId = imdbId,
            tmdbId = tmdbId,
            tvdbId = tvdbId,
            kitsuId = kitsuId,
            anilistId = anilistId,
            malId = malId,
            anidbId = anidbId,
        )
    }

    /**
     * Resolve [pattern] for [ids]. Returns null when blank, when a required
     * placeholder has no value, or when the result is not an http(s) URL.
     */
    fun resolve(
        pattern: String,
        ids: CustomPosterIds,
        type: String,
        shape: String = "poster",
    ): String? {
        if (pattern.trim().isEmpty()) return null
        val prepared = preparedFor(pattern)
        if (prepared.tokens.isEmpty()) {
            val decoded = prepared.decoded.trim()
            return if (isHttpUrl(decoded)) decoded else null
        }
        val result = if (prepared.rpdb) {
            resolveRpdbWithFallback(prepared.decoded, prepared.tokens, ids, type, shape)
        } else {
            fill(prepared.decoded, prepared.tokens, ids, type, shape)
        } ?: return null
        val trimmed = result.trim()
        return if (isHttpUrl(trimmed)) trimmed else null
    }

    /** True when [pattern] declares `{shape}` (so it can supply landscape art). */
    fun patternSupportsShape(pattern: String): Boolean {
        if (pattern.trim().isEmpty()) return false
        return preparedFor(pattern).tokens.any { it.keys.contains("shape") }
    }

    /**
     * Human-readable validation for the settings field. Null means valid; an
     * empty pattern is valid ("not configured").
     */
    fun validatePattern(pattern: String): String? {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty()) return null
        val uri = trimmed.toHttpUrlOrNull()
        if (uri == null || (uri.scheme != "http" && uri.scheme != "https") || uri.host.isEmpty()) {
            return "Enter a full URL starting with http:// or https://"
        }
        if (whitespaceRegex.containsMatchIn(trimmed)) {
            return "The URL cannot contain spaces"
        }
        val decoded = decodePatternPlaceholders(trimmed)
        var depth = 0
        for (ch in decoded) {
            if (ch == '{') depth++
            if (ch == '}') depth--
            if (depth < 0) return "Unmatched } in the URL pattern"
        }
        if (depth != 0) return "Unmatched { in the URL pattern"
        val tokens = scanTokens(decoded)
        if (decoded.contains('{') && tokens.isEmpty()) {
            return "Placeholders look like {imdb_id} or {tmdb_id}"
        }
        for (token in tokens) {
            for (key in token.keys) {
                if (!knownPlaceholders.contains(key)) {
                    return "Unknown placeholder {$key}"
                }
            }
        }
        return null
    }

    // ── Internal ─────────────────────────────────────────────────────────────

    private fun notBlank(value: String?): Boolean = !value.isNullOrBlank()

    private fun stripKindPrefix(raw: String): String = when {
        raw.startsWith("tv:") -> raw.substring(3)
        raw.startsWith("movie:") -> raw.substring(6)
        else -> raw
    }

    private fun isHttpUrl(value: String): Boolean {
        if (!(value.startsWith("http://") || value.startsWith("https://"))) return false
        val uri = value.toHttpUrlOrNull() ?: return false
        return uri.host.isNotEmpty()
    }

    private fun preparedFor(pattern: String): PreparedPosterPattern = synchronized(cacheLock) {
        preparedCache[pattern]?.let { return it }
        val decoded = decodePatternPlaceholders(pattern)
        val prepared = PreparedPosterPattern(
            decoded = decoded,
            tokens = scanTokens(decoded),
            rpdb = rpdbDomains.any { decoded.contains(it) },
        )
        if (preparedCache.size > 32) preparedCache.clear()
        preparedCache[pattern] = prepared
        prepared
    }

    private fun decodePatternPlaceholders(pattern: String): String {
        if (!pattern.contains('%')) return pattern
        return pattern
            .replace(pctOpenRegex, "{")
            .replace(pctCloseRegex, "}")
            .replace(pctPipeRegex, "|")
    }

    private fun fill(
        decoded: String,
        tokens: List<PosterToken>,
        ids: CustomPosterIds,
        type: String,
        shape: String,
    ): String? {
        if (tokens.isEmpty()) return decoded
        val (rawId, rawType) = extractRawIdAndType(ids)
        val typedId = formatTypedId(rawId, rawType, type)
        val url = StringBuilder()
        var cursor = 0
        for (token in tokens) {
            url.append(decoded, cursor, token.start)
            if (!appendToken(url, decoded, token, ids, rawType, typedId, type, shape)) {
                return null
            }
            cursor = token.end
        }
        url.append(decoded, cursor, decoded.length)
        return url.toString()
    }

    private fun appendToken(
        url: StringBuilder,
        decoded: String,
        token: PosterToken,
        ids: CustomPosterIds,
        rawType: String,
        typedId: String,
        type: String,
        shape: String,
    ): Boolean {
        if (token.keys.size > 1) {
            for (key in token.keys) {
                val value = lookup(key, ids, rawType, typedId, type, shape)
                if (value.isNullOrEmpty()) continue
                url.append(value)
                return true
            }
            return false
        }
        val value = lookup(token.keys.first(), ids, rawType, typedId, type, shape)
        if (value == null) {
            // Unknown placeholder: leave it exactly as written.
            url.append(decoded, token.start, token.end)
            return true
        }
        if (value.isEmpty() && !token.optional) return false
        url.append(value)
        return true
    }

    /** `null` means "not a known placeholder, leave as written". */
    private fun lookup(
        key: String,
        ids: CustomPosterIds,
        rawType: String,
        typedId: String,
        type: String,
        shape: String,
    ): String? = when (key) {
        "id" -> ids.id
        "id_type" -> rawType
        "typed_id" -> typedId
        "type" -> type
        "shape" -> shape
        "imdb_id" -> ids.imdbId.orEmpty()
        "tmdb_id" -> ids.tmdbId.orEmpty()
        "tvdb_id" -> ids.tvdbId.orEmpty()
        "kitsu_id" -> ids.kitsuId.orEmpty()
        "anilist_id" -> ids.anilistId.orEmpty()
        "mal_id" -> ids.malId.orEmpty()
        "anidb_id" -> ids.anidbId.orEmpty()
        else -> null
    }

    private fun scanTokens(decoded: String): List<PosterToken> {
        if (!decoded.contains('{')) return emptyList()
        val tokens = ArrayList<PosterToken>()
        var index = 0
        while (index < decoded.length) {
            val open = decoded.indexOf('{', index)
            if (open < 0) break
            val close = decoded.indexOf('}', open + 1)
            if (close < 0) break
            val token = parseToken(decoded, open, close)
            if (token != null) {
                tokens.add(token)
                index = close + 1
            } else {
                index = open + 1
            }
        }
        return tokens
    }

    private fun parseToken(decoded: String, open: Int, close: Int): PosterToken? {
        if (close <= open + 1) return null
        val optional = decoded[close - 1] == '?'
        val nameEnd = if (optional) close - 1 else close
        if (nameEnd <= open + 1) return null
        val keys = ArrayList<String>()
        var partStart = open + 1
        var cursor = partStart
        while (cursor <= nameEnd) {
            val atEnd = cursor == nameEnd
            val pipe = !atEnd && decoded[cursor] == '|'
            if (!atEnd && !pipe && !isPlaceholderChar(decoded[cursor])) {
                return null
            }
            if (atEnd || pipe) {
                if (cursor == partStart) return null
                keys.add(decoded.substring(partStart, cursor))
                partStart = cursor + 1
            }
            cursor++
        }
        return if (keys.isEmpty()) null else PosterToken(open, close + 1, optional, keys)
    }

    private fun isPlaceholderChar(ch: Char): Boolean = (ch in 'a'..'z') || ch == '_'

    private fun extractRawIdAndType(ids: CustomPosterIds): Pair<String, String> {
        val metaId = ids.id.trim()
        if (metaId.startsWith("tt")) return metaId to "imdb"
        if (metaId.startsWith("movie:") || metaId.startsWith("series:")) {
            val raw = metaId.substring(metaId.indexOf(':') + 1)
            return if (raw.startsWith("tt")) raw to "imdb" else raw to "unknown"
        }
        if (metaId.contains(':')) {
            val colon = metaId.indexOf(':')
            val prefix = metaId.substring(0, colon)
            val raw = stripKindPrefix(metaId.substring(colon + 1))
            return raw to (if (prefix == "al") "anilist" else prefix)
        }
        return metaId to "unknown"
    }

    private fun formatTypedId(
        rawId: String,
        idType: String,
        contentType: String,
    ): String {
        if (idType == "imdb") return rawId
        if (idType == "tmdb" || idType == "tvdb") {
            val prefix = if (contentType == "movie") "movie" else "series"
            return "$prefix-$rawId"
        }
        return rawId
    }

    private fun resolveRpdbWithFallback(
        pattern: String,
        tokens: List<PosterToken>,
        ids: CustomPosterIds,
        type: String,
        shape: String,
    ): String? {
        fill(pattern, tokens, ids, type, shape)?.let { return it }
        val typePrefix = if (type == "movie") "movie" else "series"
        val fallbacks = ArrayList<String>()
        when {
            pattern.contains("{imdb_id}") -> {
                if (notBlank(ids.tmdbId)) {
                    fallbacks.add(
                        pattern
                            .replace("/imdb/", "/tmdb/")
                            .replace("{imdb_id}", "$typePrefix-${ids.tmdbId}"),
                    )
                }
                if (notBlank(ids.tvdbId)) {
                    fallbacks.add(
                        pattern
                            .replace("/imdb/", "/tvdb/")
                            .replace("{imdb_id}", "$typePrefix-${ids.tvdbId}"),
                    )
                }
            }
            pattern.contains("{tmdb_id}") || pattern.contains("{type}-{tmdb_id}") -> {
                if (notBlank(ids.imdbId)) {
                    fallbacks.add(
                        pattern
                            .replace("/tmdb/", "/imdb/")
                            .replace("$typePrefix-{tmdb_id}", ids.imdbId!!)
                            .replace("{tmdb_id}", ids.imdbId),
                    )
                }
                if (notBlank(ids.tvdbId)) {
                    fallbacks.add(
                        pattern
                            .replace("/tmdb/", "/tvdb/")
                            .replace("{tmdb_id}", ids.tvdbId!!),
                    )
                }
            }
            pattern.contains("{tvdb_id}") || pattern.contains("{type}-{tvdb_id}") -> {
                if (notBlank(ids.imdbId)) {
                    fallbacks.add(
                        pattern
                            .replace("/tvdb/", "/imdb/")
                            .replace("$typePrefix-{tvdb_id}", ids.imdbId!!)
                            .replace("{tvdb_id}", ids.imdbId),
                    )
                }
                if (notBlank(ids.tmdbId)) {
                    fallbacks.add(
                        pattern
                            .replace("/tvdb/", "/tmdb/")
                            .replace("{tvdb_id}", ids.tmdbId!!),
                    )
                }
            }
        }
        for (fallback in fallbacks) {
            fill(fallback, scanTokens(fallback), ids, type, shape)?.let { return it }
        }
        return null
    }
}
