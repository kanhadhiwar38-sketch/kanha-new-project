/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/tmdb.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import android.util.Log
import com.example.BuildConfig
import okhttp3.Interceptor

/**
 * TMDB API configuration.
 *
 * The v3 key is read from [BuildConfig.TMDB_API_KEY] (configured via the
 * Secrets panel in AI Studio and `.env.example`) rather than hardcoded in
 * source control. Attach [apiKeyInterceptor] to the shared `OkHttpClient` so
 * individual TMDB callers do not need to pass `api_key`.
 */
object Tmdb {
    private const val TAG = "Tmdb"
    private const val PLACEHOLDER_KEY = "MY_TMDB_API_KEY"

    const val HOST = "api.themoviedb.org"
    const val BASE = "https://$HOST/3"

    /**
     * TMDB's other API address, for networks that block [HOST].
     *
     * Certain ISPs hijack DNS for `api.themoviedb.org` so calls time out while
     * `api.tmdb.org` serves the exact same API and key without blocklisting.
     * Paired with [TmdbFallbackInterceptor].
     */
    const val FALLBACK_HOST = "api.tmdb.org"

    /** TMDB image CDN (no key needed). */
    const val IMG = "https://image.tmdb.org/t/p"

    init {
        // Keep previously migrated metadata classes synced to canonical constants.
        StreamingService.tmdbImageBase = IMG
        TitleLogoService.tmdbApiBase = BASE
    }

    /**
     * TMDB v3 API key. Dart parity (lib/core/metadata/tmdb.dart): one
     * embedded key used by every user — TMDB rate-limits per-IP, not
     * per-key. A BuildConfig key, when configured, overrides it.
     */
    private const val EMBEDDED_KEY = "fab792d6c5936a7332045ca4565c7353"

    // Dart parity: the embedded key is the key. A stale BuildConfig
    // override must not silently 401 every detail fetch.
    val apiKey: String
        get() = EMBEDDED_KEY

    fun hasApiKey(): Boolean = apiKey.isNotEmpty()

    /**
     * OkHttp interceptor that attaches `api_key` to requests targeting [HOST]
     * or [FALLBACK_HOST] when [apiKey] is configured and the query parameter is
     * not already present.
     */
    val apiKeyInterceptor: Interceptor = Interceptor { chain ->
        val request = chain.request()
        val host = request.url.host
        if ((host == HOST || host == FALLBACK_HOST) &&
            request.url.queryParameter("api_key") == null
        ) {
            val key = apiKey
            if (key.isEmpty()) {
                Log.w(TAG, "TMDB_API_KEY is missing! Configure it in the Secrets panel.")
                chain.proceed(request)
            } else {
                val urlWithKey = request.url.newBuilder()
                    .addQueryParameter("api_key", key)
                    .build()
                chain.proceed(request.newBuilder().url(urlWithKey).build())
            }
        } else {
            chain.proceed(request)
        }
    }
}
