/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/translation/plain_text_translation_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.translation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/**
 * Translates plain text with Google's keyless translation endpoint.
 * Accepts text only — never reads or sends image, file, or page data.
 */
class PlainTextTranslationService(
    private val client: OkHttpClient = defaultClient(),
) {
    /**
     * Translates [text] from [sourceLanguage] into [targetLanguage].
     *
     * Throws [IllegalArgumentException] when the endpoint returns an empty,
     * blocked, or unrecognised response. Transport failures propagate so each
     * caller can choose how to handle them.
     */
    suspend fun translate(
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): String = withContext(Dispatchers.IO) {
        val url = ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("client", "dict-chrome-ex")
            .addQueryParameter("sl", sourceLanguage)
            .addQueryParameter("tl", targetLanguage)
            .addQueryParameter("dt", "t")
            .addQueryParameter("q", text)
            .build()
        val req = Request.Builder().url(url).build()
        val body = client.newCall(req).execute().use { resp ->
            resp.body?.string()
        }
        val translated = parseTranslatedBody(body)
        if (translated.isNullOrEmpty()) {
            throw IllegalArgumentException("Invalid translation response body")
        }
        translated
    }

    companion object {
        private const val ENDPOINT = "https://translate.googleapis.com/translate_a/single"
        private const val TIMEOUT_SECONDS = 12L

        /**
         * Extracts translated segments, joining them in endpoint order.
         * Returns `null` for an empty, HTML-blocked, or malformed body.
         */
        fun parseTranslatedBody(body: String?): String? {
            val raw = body?.trim()
            if (raw.isNullOrEmpty() || raw.startsWith('<')) return null
            return try {
                val root = JSONArray(raw)
                val segments = root.optJSONArray(0) ?: return null
                buildString {
                    for (i in 0 until segments.length()) {
                        val seg = segments.optJSONArray(i)
                        if (seg != null && seg.length() > 0 && !seg.isNull(0)) {
                            append(seg.optString(0, ""))
                        }
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
