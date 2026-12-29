/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/streaming_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

/**
 * The big services, in the order most people would expect to see them.
 *
 * TMDB's own `display_priority` is per-region and mixes the majors in with
 * long-tail catalogues — so these ids are pinned to the front in this order;
 * everything else keeps TMDB's order behind them.
 *
 * Every id below was read from the live API across IN/US/GB, not guessed.
 * Amazon and Apple appear twice on purpose: TMDB uses a different id for the
 * same service in different regions.
 */
val kPopularProviderIds: List<Int> = listOf(
    8, // Netflix
    9, // Amazon Prime Video (US, GB)
    119, // Amazon Prime Video (IN)
    337, // Disney Plus
    350, // Apple TV
    283, // Crunchyroll
    1899, // HBO Max
    15, // Hulu
    531, // Paramount Plus
    386, // Peacock Premium
    2336, // JioHotstar
    232, // Zee5
)

/**
 * Rent-and-buy stores and profile variants. Not services you subscribe to,
 * and `2` in particular ships almost the same icon as Apple TV (`350`), so the
 * rail showed what looked like Apple twice.
 */
private val notASubscription: Set<Int> = setOf(
    2, // Apple TV Store — rent/buy
    3, // Google Play Movies — rent/buy
    10, // Amazon Video — rent/buy
    68, // Microsoft Store — rent/buy
    192, // YouTube — free/rent, not a subscription catalogue
    175, // Netflix Kids — a profile, not a service
    2285, // JustWatch TV — the comparison site's own channel
)

/**
 * Whether this entry is a streaming service someone can subscribe to.
 *
 * Filters out resellers (`<name> Amazon Channel`, `<name> Apple TV channel`),
 * rent/buy stores, profile variants, and ad-supported duplicates.
 */
fun isSubscribableService(id: Int, name: String): Boolean {
    if (notASubscription.contains(id)) return false
    val n = name.lowercase().trim()
    return !n.endsWith("channel") &&
        !n.endsWith("store") &&
        !n.endsWith("kids") &&
        !n.contains("with ads")
}

/**
 * One streaming service as TMDB knows it in a given country.
 *
 * The logo is TMDB's own `logo_path`, served from its image CDN exactly like
 * a poster. Nothing brand-owned is ever shipped in this repo.
 */
data class StreamingService(
    /** TMDB `provider_id` — the value `with_watch_providers` takes. */
    val id: Int,
    val name: String,
    val logoPath: String?,
    /** TMDB `display_priority`: lower sorts first, and it is region-specific. */
    val priority: Int,
) {
    /**
     * Logos are small and often wide; `original` is the only size TMDB
     * guarantees for every provider.
     */
    val logoUrl: String?
        get() = logoPath?.let { "$tmdbImageBase/original$it" }

    companion object {
        /** Overridden by `Tmdb.IMG` once `lib/core/metadata/tmdb.dart` is migrated. */
        internal var tmdbImageBase: String = "https://image.tmdb.org/t/p"

        /**
         * Returns `null` when the row cannot identify a service (missing/invalid
         * `provider_id` or empty `provider_name`).
         */
        fun fromJson(m: Map<String, Any?>): StreamingService? {
            val id = exactIntOrNull(m["provider_id"]) ?: return null
            val name = m["provider_name"] as? String ?: return null
            if (name.isEmpty()) return null
            val logo = m["logo_path"] as? String
            val priority = exactIntOrNull(m["display_priority"]) ?: 9999
            return StreamingService(
                id = id,
                name = name,
                logoPath = logo?.takeIf { it.isNotEmpty() },
                priority = priority,
            )
        }

        private fun exactIntOrNull(value: Any?): Int? = when (value) {
            is Int -> value
            is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
            is Double -> {
                val asLong = value.toLong()
                if (value == asLong.toDouble() && asLong in Int.MIN_VALUE..Int.MAX_VALUE) {
                    asLong.toInt()
                } else {
                    null
                }
            }
            else -> null
        }
    }
}
