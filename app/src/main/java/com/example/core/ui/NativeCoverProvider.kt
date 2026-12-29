/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/native_cover_provider.dart & lib/core/ui/native_page_provider.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import coil.request.ImageRequest
import com.example.core.aniyomi.AniyomiImage
import com.example.core.mihon.MihonImage
import okhttp3.Headers

/**
 * Resolves a Coil model/data object for covers: routes Cloudflare-walled
 * Aniyomi (`x-ani-src`) and Mihon (`x-mihon-src`) covers through their native
 * `cf_clearance`-carrying bridge keys; every other URL returns the plain URL.
 */
fun nativeCoverModel(url: String, headers: Map<String, String>?): Any {
    headers?.get("x-ani-src")?.toLongOrNull()?.let { return AniyomiImage(it, url) }
    headers?.get("x-mihon-src")?.toLongOrNull()?.let { return MihonImage(it, url) }
    return url
}

/**
 * Native bridge model for a chapter page when the extension rewrites or
 * unscrambles image bytes (`x-ani-src` / `x-mihon-src`), or `null` when
 * standard Coil disk-cached loading should be used.
 */
fun nativePageModel(url: String, headers: Map<String, String>?): Any? {
    headers?.get("x-ani-src")?.toLongOrNull()?.let { return AniyomiImage(it, url) }
    headers?.get("x-mihon-src")?.toLongOrNull()?.let { return MihonImage(it, url) }
    return null
}

/**
 * Builds a Coil [ImageRequest] for a cover image, preserving HTTP headers when
 * using standard network loading and stripping internal native marker keys.
 */
fun nativeCoverRequest(
    context: Context,
    url: String,
    headers: Map<String, String>? = null,
    crossfade: Boolean = true,
): ImageRequest {
    val model = nativeCoverModel(url, headers)
    return ImageRequest.Builder(context)
        .data(model)
        .crossfade(crossfade)
        .apply {
            if (model is String && !headers.isNullOrEmpty()) {
                val hb = Headers.Builder()
                headers.forEach { (k, v) ->
                    if (k != "x-ani-src" && k != "x-mihon-src") {
                        hb.add(k, v)
                    }
                }
                headers(hb.build())
            }
        }
        .build()
}
