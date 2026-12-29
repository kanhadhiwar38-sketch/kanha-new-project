/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_picker_artwork.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import com.example.core.AppConfig
import com.example.core.hive.SafeBox
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class ProfilePickerArtwork(
    private val box: SafeBox,
    private val fetchManifest: suspend () -> Any?,
) {
    private var manifestImages: List<String>? = null
    private var nextIndex: Int = 0

    val cachedUrl: String?
        get() {
            val raw = box[LAST_URL_KEY] as? String ?: return null
            val uri = raw.toHttpUrlOrNull() ?: return null
            val manifestHost = AppConfig.PROFILE_PICKER_ARTWORK_MANIFEST_URL.toHttpUrlOrNull()?.host
            val segs = uri.pathSegments.filter { it.isNotEmpty() }
            if (!uri.isHttps ||
                (uri.host != manifestHost && uri.host != LEGACY_HOST) ||
                uri.query != null ||
                segs.size != 2 ||
                segs.first() != "profile-picker" ||
                !FILE_NAME_REGEX.matches(segs.last())
            ) {
                return null
            }
            return uri.toString()
        }

    val canRotate: Boolean
        get() = (manifestImages?.size ?: 0) > 1

    suspend fun next(): String? {
        val images = manifestImages ?: imagesFrom(readManifest()).also { manifestImages = it }
        if (images.isEmpty()) return cachedUrl
        val picked = images[nextIndex]
        if (nextIndex == 0) {
            box.put(LAST_URL_KEY, picked)
        }
        nextIndex = (nextIndex + 1) % images.size
        return picked
    }

    private suspend fun readManifest(): Any? = runCatching { fetchManifest() }.getOrNull()

    companion object {
        const val LAST_URL_KEY: String = "profile_picker_artwork_last_url"
        private const val MAX_IMAGES = 3
        private const val LEGACY_HOST = "pub-a8b67f6edb404cb1b7545e19bc2b5b94.r2.dev"
        private val FILE_NAME_REGEX = Regex("^[a-zA-Z0-9_-]{1,64}\\.(?:webp|png|jpe?g)$", RegexOption.IGNORE_CASE)

        internal fun imagesFrom(manifest: Any?): List<String> {
            val map = manifest as? Map<*, *> ?: return emptyList()
            val rawList = map["images"] as? List<*> ?: return emptyList()
            val base = AppConfig.PROFILE_PICKER_ARTWORK_MANIFEST_URL.toHttpUrlOrNull() ?: return emptyList()
            val images = ArrayList<String>(MAX_IMAGES)
            for (item in rawList) {
                if (item !is String || !FILE_NAME_REGEX.matches(item)) continue
                val resolved = base.resolve(item)?.toString() ?: continue
                images.add(resolved)
                if (images.size == MAX_IMAGES) break
            }
            return images
        }
    }
}
