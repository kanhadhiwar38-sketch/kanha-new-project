/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/tmdb_fallback.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Retries a TMDB call that never got an answer on [Tmdb.FALLBACK_HOST].
 *
 * A network that blocks TMDB fails with a timeout or dead connection and never
 * a real HTTP status, which separates ISP blocking from "no such id".
 *
 * Deliberately narrow:
 * - a genuine HTTP response (e.g. 404) passes straight through;
 * - a request to any other host is ignored;
 * - the retry targets [Tmdb.FALLBACK_HOST], so it cannot match again and loop;
 * - if the retry fails too, the ORIGINAL [IOException] is rethrown so callers
 *   never see `api.tmdb.org` in an error message when they did not ask for it.
 */
class TmdbFallbackInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        if (originalRequest.url.host != Tmdb.HOST) {
            return chain.proceed(originalRequest)
        }
        return try {
            chain.proceed(originalRequest)
        } catch (originalError: IOException) {
            val fallbackUrl = originalRequest.url.newBuilder()
                .host(Tmdb.FALLBACK_HOST)
                .build()
            val fallbackRequest = originalRequest.newBuilder()
                .url(fallbackUrl)
                .build()
            try {
                chain.proceed(fallbackRequest)
            } catch (_: IOException) {
                // Blocked there too, or simply offline — rethrow the original error.
                throw originalError
            }
        }
    }
}
