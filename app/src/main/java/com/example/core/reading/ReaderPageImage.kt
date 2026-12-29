/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/reader_page_image.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import okhttp3.Headers

/**
 * Retains a displayed page while the same [pageUrl] resolves at a new zoom size
 * (gapless playback equivalent for Jetpack Compose).
 */
@Composable
fun ReaderPageImage(
    pageUrl: String,
    model: Any?,
    contentScale: ContentScale,
    onLoaded: () -> Unit,
    modifier: Modifier = Modifier,
    headers: Map<String, String>? = null,
    decodeWidthPx: Int? = null,
    colorFilter: ColorFilter? = null,
    contentDescription: String? = null,
    placeholder: @Composable (progress: Float?) -> Unit,
    error: @Composable (throwable: Throwable) -> Unit,
) {
    val context = LocalContext.current
    var hasFrame by remember(pageUrl) { mutableStateOf(false) }
    var lastSuccessPainter by remember(pageUrl) { mutableStateOf<Painter?>(null) }

    val request = remember(pageUrl, model, headers, decodeWidthPx, context) {
        ImageRequest.Builder(context)
            .data(model ?: pageUrl)
            .apply {
                if (!headers.isNullOrEmpty()) {
                    val hb = Headers.Builder()
                    headers.forEach { (k, v) -> hb.add(k, v) }
                    headers(hb.build())
                }
                if (decodeWidthPx != null && decodeWidthPx > 0) {
                    size(coil.size.Size(coil.size.Dimension(decodeWidthPx), coil.size.Dimension.Undefined))
                }
                crossfade(false)
            }
            .build()
    }

    val painter = rememberAsyncImagePainter(model = request)
    val state = painter.state

    LaunchedEffect(state, pageUrl) {
        if (state is AsyncImagePainter.State.Success) {
            hasFrame = true
            lastSuccessPainter = painter
            onLoaded()
        }
    }

    Box(modifier = modifier) {
        when (state) {
            is AsyncImagePainter.State.Success -> {
                Image(
                    painter = painter,
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    colorFilter = colorFilter,
                    modifier = Modifier.matchParentSize(),
                )
            }

            is AsyncImagePainter.State.Error -> {
                val retained = lastSuccessPainter
                if (hasFrame && retained != null) {
                    Image(
                        painter = retained,
                        contentDescription = contentDescription,
                        contentScale = contentScale,
                        colorFilter = colorFilter,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    error(state.result.throwable)
                }
            }

            else -> {
                val retained = lastSuccessPainter
                if (hasFrame && retained != null) {
                    Image(
                        painter = retained,
                        contentDescription = contentDescription,
                        contentScale = contentScale,
                        colorFilter = colorFilter,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    placeholder(null)
                }
            }
        }
    }
}
