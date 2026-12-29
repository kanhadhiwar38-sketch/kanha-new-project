/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_image_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import android.content.Context
import android.webkit.MimeTypeMap
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.ImageRequest
import coil.request.Options
import com.example.core.logging.AppLogger
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.Buffer

/**
 * Key for loading Cloudflare-gated Mihon covers and pages through the owning
 * source's native `OkHttpClient`.
 */
data class MihonImage(
    val sourceId: Long,
    val url: String,
)

/** Native bridge hook for `zangetsu/mihon` `getImage`. */
object MihonNativeImageBridge {
    @Volatile
    var fetcher: (suspend (sourceId: Long, url: String) -> ByteArray?)? = null
}

/** Coil [Fetcher] that fetches [MihonImage] bytes via [MihonNativeImageBridge]. */
class MihonCoilFetcher(
    private val data: MihonImage,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        try {
            val bridge = MihonNativeImageBridge.fetcher
                ?: throw IllegalStateException("Mihon native image bridge unavailable")
            val bytes = bridge(data.sourceId, data.url)
            if (bytes == null || bytes.isEmpty()) {
                throw IllegalStateException(
                    "MihonImage: native getImage returned empty bytes for ${data.url}",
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
                    context = MihonImageHelper.appContext
                        ?: throw IllegalStateException("MihonImageHelper.appContext unset"),
                ),
                mimeType = mime,
                dataSource = DataSource.NETWORK,
            )
        } catch (e: Throwable) {
            val host = data.url.toHttpUrlOrNull()?.host
            AppLogger.instance.log(
                "[mihon-image] src=${data.sourceId} host=$host failed: $e",
                level = "E",
            )
            throw e
        }
    }

    class Factory : Fetcher.Factory<MihonImage> {
        override fun create(
            data: MihonImage,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = MihonCoilFetcher(data)
    }
}

/**
 * Selects either a native CF-aware [MihonImage] data model (when [headers]
 * carries `x-mihon-src`) or the normal URL + cleaned headers for Coil.
 */
object MihonImageHelper {
    @Volatile
    var appContext: Context? = null

    fun modelFor(url: String, headers: Map<String, String>?): Any {
        val marker = headers?.get("x-mihon-src")
        val id = marker?.toLongOrNull()
        return if (id != null) MihonImage(id, url) else url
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
                        if (k != "x-mihon-src") hb.add(k, v)
                    }
                    headers(hb.build())
                }
            }
            .build()
    }
}
