/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/anilist/anilist_network_policy.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.anilist

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Raised when AniList has rate-limited us and the window has not passed.
 * Carries the wait in milliseconds so the UI can say how long.
 */
class AniListRateLimited(
    val retryAfterMs: Long,
) : IOException("AniListRateLimited(${(retryAfterMs / 1000L).coerceIn(1L, 3600L)}s)") {
    val seconds: Int
        get() = (retryAfterMs / 1000L).toInt().coerceIn(1, 3600)
}

/**
 * AniList's own network budget and rate-limit window as an OkHttp [Interceptor].
 *
 * Gives `graphql.anilist.co` a 30s read/write budget, ensures `Referer`, and
 * short-circuits subsequent calls during an active 429 `Retry-After` window.
 */
class AniListNetworkPolicy(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : Interceptor {
    @Volatile
    private var limitedUntilMs: Long? = null

    /** Remaining cooldown in ms, or null when not rate-limited. */
    val retryAfterMs: Long?
        get() {
            val until = limitedUntilMs ?: return null
            val left = until - nowMs()
            if (left > 0L) return left
            limitedUntilMs = null
            return null
        }

    val isLimited: Boolean
        get() = retryAfterMs != null

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.url.host != HOST) {
            return chain.proceed(original)
        }

        retryAfterMs?.let { left ->
            throw AniListRateLimited(left)
        }

        val budgetedChain = chain
            .withReadTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .withWriteTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)

        val req = original.newBuilder()
            .header(REFERER_HEADER, REFERER_VALUE)
            .build()

        val response = budgetedChain.proceed(req)
        if (response.code == 429) {
            val waitMs = retryAfterOf(response) ?: FALLBACK_RETRY_AFTER_MS
            limitedUntilMs = nowMs() + waitMs
            response.close()
            throw AniListRateLimited(waitMs)
        }
        return response
    }

    companion object {
        const val HOST = "graphql.anilist.co"
        const val READ_TIMEOUT_SEC = 30
        const val FALLBACK_RETRY_AFTER_MS = 60_000L
        const val REFERER_HEADER = "Referer"
        const val REFERER_VALUE = "https://anilist.co/"

        private fun retryAfterOf(res: Response): Long? {
            val raw = res.header("retry-after")?.trim() ?: return null
            val secs = raw.toLongOrNull() ?: return null
            return secs * 1000L
        }
    }
}

/** Extract [AniListRateLimited] if [e] or its causal chain carries one. */
fun aniListRateLimitOf(e: Throwable?): AniListRateLimited? {
    var cur: Throwable? = e
    var depth = 0
    while (cur != null && depth < 8) {
        if (cur is AniListRateLimited) return cur
        cur = cur.cause
        depth++
    }
    return null
}
