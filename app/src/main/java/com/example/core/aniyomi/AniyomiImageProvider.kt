/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_image_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import android.content.Context
import android.webkit.MimeTypeMap
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.ImageRequest
import coil.request.Options
import okio.Buffer
import okhttp3.Headers

/**
 * Key for loading Cloudflare-walled Aniyomi thumbnails through the owning
 * source's native `OkHttpClient`.
 */
data class AniyomiImage(
    val sourceId: Long,
    val url: String,
)

/** Native bridge hook for `zangetsu/aniyomi` `getImage`. */
object AniyomiNativeImageBridge {
    @Volatile
    var fetcher: (suspend (sourceId: Long, url: String) -> ByteArray?)? = null
}

/**
 * Coil [Fetcher] that fetches [AniyomiImage] bytes via [AniyomiNativeImageBridge].
 */
class AniyomiCoilFetcher(
    private val data: AniyomiImage,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bridge = AniyomiNativeImageBridge.fetcher
            ?: throw IllegalStateException("Aniyomi native image bridge unavailable")
        val bytes = bridge(data.sourceId, data.url)
        if (bytes == null || bytes.isEmpty()) {
            throw IllegalStateException(
                "AniyomiImage: native getImage returned empty bytes for ${data.url}",
            )
        }
        val ext = data.url.substringBefore('?').substringAfterLast('.', "")
        val mime = if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase())
        } else {
            null
        }
        return SourceResult(
            source = coil.decode.ImageSource(
                source = Buffer().write(bytes),
                context = AniyomiImageHelper.appContext
                    ?: throw IllegalStateException("AniyomiImageHelper.appContext unset"),
            ),
            mimeType = mime,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory : Fetcher.Factory<AniyomiImage> {
        override fun create(
            data: AniyomiImage,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = AniyomiCoilFetcher(data)
    }
}

/**
 * Selects either a native CF-aware [AniyomiImage] data model (when [headers]
 * carries `x-ani-src`) or the normal URL + cleaned headers for Coil.
 */
object AniyomiImageHelper {
    @Volatile
    var appContext: Context? = null

    fun modelFor(url: String, headers: Map<String, String>?): Any {
        val marker = headers?.get("x-ani-src")
        val id = marker?.toLongOrNull()
        return if (id != null) AniyomiImage(id, url) else url
    }

    fun requestFor(
        context: Context,
        url: String,
        headers: Map<String, String>? = null,
    ): ImageRequest {
        val model = modelFor(url, headers)
        return ImageRequest.Builder(context)
            .data(model)
            .apply {
                if (model is String && !headers.isNullOrEmpty()) {
                    val hb = Headers.Builder()
                    headers.forEach { (k, v) ->
                        if (k != "x-ani-src") hb.add(k, v)
                    }
                    headers(hb.build())
                }
            }
            .build()
    }
}
