/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/tmdb_hero_banner.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import coil.imageLoader
import com.example.core.di.sl
import com.example.core.metadata.TitleLogoService
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Resolves and precaches each anime item's TMDB backdrop independently since
 * AniList's own `bannerImage` is often missing or low-res.
 */
fun loadTmdbBanners(
    items: List<MediaItem>,
    cache: Map<String, String>,
    context: Context,
    scope: CoroutineScope,
    isActive: () -> Boolean,
    onResolved: (id: String, url: String) -> Unit,
) {
    val service = sl.getOrNull<TitleLogoService>() ?: return
    for (item in items) {
        if (item.type != ProviderType.ANIME || cache.containsKey(item.id)) continue
        scope.launch {
            runCatching {
                val url = service.bannerFor(item) ?: return@launch
                if (!isActive()) return@launch
                runCatching {
                    context.imageLoader.execute(
                        nativeCoverRequest(context, url, item.coverHeaders, crossfade = false),
                    )
                }
                if (!isActive()) return@launch
                onResolved(item.id, url)
            }
        }
    }
}

fun tmdbBannerFor(item: MediaItem, cache: Map<String, String>): String? =
    if (item.type == ProviderType.ANIME) (cache[item.id] ?: item.banner) else item.banner
