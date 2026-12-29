/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_remote.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

class StremioRemote(
    private val endpoint: URI,
    private val accessToken: () -> String?,
    private val currentUserId: () -> String?,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    init {
        val scheme = endpoint.scheme?.lowercase(Locale.ROOT)
        require(
            scheme == "https" &&
                !endpoint.host.isNullOrBlank() &&
                endpoint.query == null &&
                endpoint.fragment == null &&
                endpoint.userInfo == null,
        ) {
            "Addon sync requires an HTTPS endpoint"
        }
    }

    suspend fun request(
        owner: String,
        action: String,
        body: Map<String, Any?>,
    ): LinkedHashMap<String, Any?> {
        val token = accessToken()
        if (owner != currentUserId() || token.isNullOrEmpty()) {
            throw StremioBackupException("Sign in to sync addons.")
        }
        require(action in ALLOWED_ACTIONS) { "Invalid addon action" }

        return withContext(Dispatchers.IO) {
            try {
                val target = endpoint.resolve("/stremio/v1/$action").toString()
                val req = Request.Builder()
                    .url(target)
                    .header("Authorization", "Bearer $token")
                    .post(JSONObject(body).toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (owner != currentUserId() ||
                        resp.code != 200 ||
                        raw.toByteArray(Charsets.UTF_8).size > MAX_RESPONSE_BYTES
                    ) {
                        throw IllegalStateException("Sync response invalid")
                    }
                    jsonObjectToMap(JSONObject(raw))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                throw StremioBackupException(
                    "Addon sync is unavailable. Your local addons are unchanged.",
                )
            }
        }
    }

    fun dispose() {
        client.dispatcher.executorService.shutdown()
    }

    companion object {
        private val ALLOWED_ACTIONS = setOf("configuration", "seal", "open")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
