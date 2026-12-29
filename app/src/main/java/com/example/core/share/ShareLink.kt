/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/share/share_link.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.share

import android.net.Uri
import com.example.core.Environment
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType

/**
 * Encodes a [MediaItem] into a short shareable web link and decodes an incoming
 * `zangetsu://open?...` deep link back into a [MediaItem].
 */
object ShareLink {
    fun forItem(item: MediaItem): String {
        val builder = Uri.parse(Environment.SITE_OPEN_URL).buildUpon()
            .appendQueryParameter("s", item.sourceId)
            .appendQueryParameter("u", item.url)
            .appendQueryParameter("t", item.title)
            .appendQueryParameter("y", if (item.type == ProviderType.MOVIE) "m" else "a")
        val cover = item.cover
        if (!cover.isNullOrEmpty()) {
            builder.appendQueryParameter("c", cover)
        }
        val savedFrom = item.savedFrom
        if (!savedFrom.isNullOrEmpty()) {
            builder.appendQueryParameter("p", savedFrom)
        }
        return builder.build().toString()
    }

    fun shareText(item: MediaItem): String =
        "${item.title}\n\nWatch on Zangetsu:\n${forItem(item)}"

    fun watchUrl(
        sourceId: String,
        url: String?,
        title: String,
        type: ProviderType,
        cover: String? = null,
        savedFrom: String? = null,
    ): String? {
        if (sourceId.isEmpty() || url.isNullOrEmpty()) return null
        return forItem(
            MediaItem(
                id = url,
                title = title,
                url = url,
                type = type,
                sourceId = sourceId,
                cover = cover?.takeIf { it.isNotEmpty() },
                savedFrom = savedFrom,
            ),
        )
    }

    fun parse(uri: Uri): MediaItem? {
        if (uri.scheme != Environment.OPEN_LINK_SCHEME ||
            uri.host != Environment.OPEN_LINK_HOST
        ) {
            return null
        }
        val s = uri.getQueryParameter("s")
        val u = uri.getQueryParameter("u")
        if (s.isNullOrEmpty() || u.isNullOrEmpty()) return null
        val c = uri.getQueryParameter("c")
        return MediaItem(
            id = u,
            title = uri.getQueryParameter("t").orEmpty(),
            url = u,
            type = if (uri.getQueryParameter("y") == "m") ProviderType.MOVIE else ProviderType.ANIME,
            sourceId = s,
            cover = c?.takeIf { it.isNotEmpty() },
            savedFrom = uri.getQueryParameter("p"),
        )
    }
}
