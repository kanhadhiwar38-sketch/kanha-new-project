/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/banner_image_preloader.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import coil.imageLoader
import coil.request.ImageRequest
import com.example.core.di.sl
import com.example.core.metadata.TitleLogoService
import com.example.core.models.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Warms only adjacent hero banner slides (artwork + TMDB title logo) using Coil
 * and [TitleLogoService].
 */
class BannerImagePreloader(
    private val loadRequest: (suspend (Context, ImageRequest) -> Unit)? = null,
) {
    private var lastItems: List<MediaItem> = emptyList()
    private var lastIndex: Int? = null
    private var generation: Int = 0
    private var disposed: Boolean = false

    fun warm(
        context: Context,
        scope: CoroutineScope,
        items: List<MediaItem>,
        index: Int,
        artwork: (MediaItem) -> ImageRequest?,
    ) {
        if (disposed || items.size < 2) return
        val realIndex = ((index % items.size) + items.size) % items.size
        if (lastIndex == realIndex && lastItems == items) return

        lastItems = items.toList()
        lastIndex = realIndex
        val gen = ++generation
        val neighbours = linkedSetOf(
            (realIndex + 1) % items.size,
            (realIndex - 1 + items.size) % items.size,
        )
        for (i in neighbours) {
            scope.launch {
                warmItem(context, items[i], artwork, gen)
            }
        }
    }

    private fun isCurrent(gen: Int): Boolean = !disposed && gen == generation

    private suspend fun warmItem(
        context: Context,
        item: MediaItem,
        artwork: (MediaItem) -> ImageRequest?,
        gen: Int,
    ) {
        runCatching {
            val req = artwork(item) ?: return@runCatching
            if (loadRequest != null) {
                loadRequest.invoke(context, req)
            } else {
                context.imageLoader.execute(req)
            }
        }
        if (!isCurrent(gen)) return
        val logoService = sl.getOrNull<TitleLogoService>() ?: return
        runCatching {
            val logo = logoService.logoFor(item)
            if (!isCurrent(gen) || logo.isNullOrEmpty()) return@runCatching
            val req = ImageRequest.Builder(context).data(logo).crossfade(false).build()
            if (loadRequest != null) {
                loadRequest.invoke(context, req)
            } else {
                context.imageLoader.execute(req)
            }
        }
    }

    fun dispose() {
        disposed = true
        generation++
    }
}
