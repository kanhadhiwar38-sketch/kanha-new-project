/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/klipy_gif_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.Environment
import com.example.core.supabase.SupabaseService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class KlipyGif(
    val slug: String,
    val title: String,
    val thumbnailUrl: String,
    val avatarUrl: String,
) {
    companion object {
        fun fromJson(value: Any?): KlipyGif? {
            if (value !is JSONObject && value !is Map<*, *>) return null
            val slug = when (value) {
                is JSONObject -> value.opt("slug")
                is Map<*, *> -> value["slug"]
                else -> null
            } as? String ?: return null
            if (klipyAvatarSlug(klipyAvatarReference(slug)) == null) return null

            val files = when (value) {
                is JSONObject -> value.opt("file")
                is Map<*, *> -> value["file"]
                else -> null
            } ?: return null

            val thumbnail = mediaUrl(files, listOf("xs", "sm", "md", "hd")) ?: return null
            val avatar = mediaUrl(files, listOf("sm", "md", "xs", "hd")) ?: return null
            val title = when (value) {
                is JSONObject -> value.opt("title") as? String
                is Map<*, *> -> value["title"] as? String
                else -> null
            }.orEmpty()

            return KlipyGif(
                slug = slug,
                title = title,
                thumbnailUrl = thumbnail,
                avatarUrl = avatar,
            )
        }
    }
}

class KlipyGifService(
    private val httpClient: OkHttpClient,
    baseUrl: String,
    private val accessToken: () -> String?,
) {
    private val baseUrl: String = baseUrl.trimEnd('/')
    private val avatarUrls = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    val isConfigured: Boolean
        get() {
            val uri = baseUrl.toHttpUrlOrNull() ?: return false
            return uri.isHttps &&
                uri.host.isNotEmpty() &&
                uri.encodedUsername.isEmpty() &&
                uri.encodedPassword.isEmpty() &&
                uri.query == null &&
                uri.fragment == null
        }

    val isSignedIn: Boolean
        get() = tokenOrNull != null

    private val tokenOrNull: String?
        get() = runCatching {
            accessToken()?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    fun search(query: String): List<KlipyGif> = emptyList()

    suspend fun searchAsync(query: String): List<KlipyGif> {
        val token = tokenOrNull ?: return emptyList()
        if (!isConfigured || query.trim().isEmpty()) return emptyList()
        val url = "${endpoint("gifs/search")}".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", query)
            ?.build()
            ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val body = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("KLIPY search HTTP ${resp.code}")
                }
                resp.body?.string().orEmpty()
            }
            val parsed = runCatching { JSONObject(body) }.getOrNull()
            rows(parsed).mapNotNull { KlipyGif.fromJson(it) }
        }
    }

    /** Resolves older profiles that stored only a KLIPY slug. */
    suspend fun avatarUrlForSlug(slug: String): String? {
        val token = tokenOrNull
        if (!isConfigured || token == null || klipyAvatarSlug(klipyAvatarReference(slug)) == null) {
            return null
        }
        val existing = avatarUrls[slug]
        if (existing != null) return existing.await()

        val created = CompletableDeferred<String?>()
        val race = avatarUrls.putIfAbsent(slug, created)
        if (race != null) return race.await()

        return try {
            val resolved = resolveAvatar(slug, token)
            created.complete(resolved)
            resolved
        } catch (e: CancellationException) {
            avatarUrls.remove(slug, created)
            created.cancel(e)
            throw e
        } catch (_: Throwable) {
            avatarUrls.remove(slug, created)
            created.complete(null)
            null
        }
    }

    suspend fun registerSelection(gif: KlipyGif, query: String) {
        val token = tokenOrNull ?: return
        if (!isConfigured) return
        withContext(Dispatchers.IO) {
            runCatching {
                val encodedSlug = URLEncoder.encode(gif.slug, "UTF-8").replace("+", "%20")
                val payload = JSONObject().put("q", query).toString()
                val req = Request.Builder()
                    .url(endpoint("gifs/share/$encodedSlug"))
                    .header("Authorization", "Bearer $token")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    private suspend fun resolveAvatar(slug: String, token: String): String? =
        withContext(Dispatchers.IO) {
            try {
                val url = endpoint("gifs/items").toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("slugs", slug)
                    ?.build()
                    ?: return@withContext null
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
                val text = httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        avatarUrls.remove(slug)
                        return@withContext null
                    }
                    resp.body?.string().orEmpty()
                }
                val body = runCatching { JSONObject(text) }.getOrNull()
                for (row in rows(body)) {
                    val gif = KlipyGif.fromJson(row)
                    if (gif?.slug == slug) return@withContext gif.avatarUrl
                }
                null
            } catch (_: Throwable) {
                avatarUrls.remove(slug)
                null
            }
        }

    private fun endpoint(path: String): String = "$baseUrl/$path"

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val shared: KlipyGifService by lazy {
            val client = OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .build()
            val vpsBase = Environment.VPS_SYNC_URL.trimEnd('/')
            val service = SupabaseService()
            KlipyGifService(
                httpClient = client,
                baseUrl = "$vpsBase/klipy/v1",
                accessToken = { service.client.auth.currentSession?.accessToken },
            )
        }

        private fun rows(body: JSONObject?): List<Any?> {
            if (body == null || body.opt("result") != true) return emptyList()
            val data = body.optJSONObject("data") ?: return emptyList()
            val arr: JSONArray = data.optJSONArray("data") ?: return emptyList()
            val out = ArrayList<Any?>(arr.length())
            for (i in 0 until arr.length()) {
                out.add(arr.opt(i))
            }
            return out
        }
    }
}

private fun mediaUrl(files: Any, sizes: List<String>): String? {
    for (size in sizes) {
        val formats = when (files) {
            is JSONObject -> files.opt(size)
            is Map<*, *> -> files[size]
            else -> null
        } ?: continue
        val image = when (formats) {
            is JSONObject -> formats.opt("gif")
            is Map<*, *> -> formats["gif"]
            else -> null
        } ?: continue
        val value = when (image) {
            is JSONObject -> image.opt("url") as? String
            is Map<*, *> -> image["url"] as? String
            else -> null
        } ?: continue
        if (isKlipyAvatarMediaUrl(value)) return value
    }
    return null
}
