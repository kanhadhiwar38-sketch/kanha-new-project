/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/banner_actions.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import com.example.core.di.sl
import com.example.core.metadata.TitleLogoService
import com.example.core.models.MediaItem
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.Deferred

/**
 * TMDB title logo when available, falling back to formatted title text.
 */
@Composable
fun BannerTitleLogo(
    item: MediaItem,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 44.dp,
    maxWidthFactor: Float = 0.72f,
    align: TextAlign = TextAlign.Center,
    fontSizeSp: Float = 24f,
    onTap: (() -> Unit)? = null,
) {
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    // Seed from the synchronous logo cache: a prefetched logo renders on the
    // first frame instead of swapping in over the text title mid-transition.
    // A new item starts from its own cache entry (null = text), never the
    // previous item's logo.
    var url by remember(item.id, item.sourceId, item.titleLogo) {
        mutableStateOf(sl.getOrNull<TitleLogoService>()?.cachedLogoFor(item))
    }
    var failedUrl by remember(item.id, item.sourceId, item.titleLogo) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id, item.sourceId, item.titleLogo, failedUrl) {
        val service = sl.getOrNull<TitleLogoService>() ?: return@LaunchedEffect
        val resolved = runCatching {
            val prevFailed = failedUrl
            if (prevFailed == null) {
                service.logoFor(item)
            } else {
                service.fallbackFor(item, prevFailed)
            }
        }.getOrNull()
        if (resolved != null || failedUrl != null) {
            url = resolved
        }
    }

    val tapMod = if (onTap != null) {
        modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onTap)
    } else {
        modifier
    }

    val activeUrl = url
    if (!activeUrl.isNullOrEmpty() && activeUrl != failedUrl) {
        AsyncImage(
            model = activeUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Fit,
            alignment = if (align == TextAlign.Start) Alignment.CenterStart else Alignment.Center,
            onState = { state ->
                if (state is AsyncImagePainter.State.Error &&
                    item.sourceId == TitleLogoService.stremioSourceId
                ) {
                    failedUrl = activeUrl
                } else if (state is AsyncImagePainter.State.Error) {
                    url = null
                }
            },
            modifier = tapMod
                .heightIn(max = maxHeight)
                .widthIn(max = screenW * maxWidthFactor),
        )
    } else {
        Text(
            text = item.title,
            textAlign = align,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = AppText.largeTitle.copy(
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.04f).sp,
                letterSpacing = (-0.4).sp,
            ),
            modifier = tapMod,
        )
    }
}

/**
 * Genres and episode/chapter count or release year line rendered under banners.
 */
@Composable
fun BannerMetaLine(
    metaDeferred: Deferred<HeroMeta?>?,
    modifier: Modifier = Modifier,
    reading: Boolean = false,
    align: TextAlign = TextAlign.Center,
    compact: Boolean = false,
) {
    val meta by produceState<HeroMeta?>(initialValue = null, metaDeferred) {
        value = metaDeferred?.let { runCatching { it.await() }.getOrNull() }
    }
    val m = meta ?: return
    val parts = buildList {
        addAll(m.genres.take(if (compact) 1 else 2))
        if (m.episodeCount > 1) {
            add("${m.episodeCount} ${if (reading) "Chapters" else "Episodes"}")
        } else if (!m.year.isNullOrEmpty()) {
            add(m.year)
        }
    }
    if (parts.isEmpty()) return

    Text(
        text = parts.joinToString("  ·  ").uppercase(),
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = AppText.caption.copy(
            fontSize = if (compact) 8.5.sp else 9.5.sp,
            color = Color.White.copy(alpha = if (compact) 0.78f else 0.64f),
            fontWeight = FontWeight.Medium,
            letterSpacing = if (compact) 1.4.sp else 2.1.sp,
        ),
        modifier = modifier,
    )
}

/**
 * Glass/solid circular control used in alternative hero banners. Keeps at least
 * a 48.dp interactive touch target while rendering the visual [size] circle.
 */
@Composable
fun BannerCircleButton(
    icon: ImageVector,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    filled: Boolean = false,
    active: Boolean = false,
    semanticLabel: String? = null,
) {
    val base = modifier
        .minimumInteractiveComponentSize()
        .clip(CircleShape)
        .let {
            if (semanticLabel != null) {
                it.semantics { contentDescription = semanticLabel }
            } else {
                it
            }
        }
        .clickable(role = Role.Button, onClick = onTap)

    Box(
        modifier = base,
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .then(
                    if (filled) {
                        Modifier
                            .shadow(12.dp, CircleShape)
                            .background(Color.White, CircleShape)
                    } else {
                        Modifier
                            .background(Color.White.copy(alpha = 0.16f), CircleShape)
                            .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    filled -> AppColors.bg
                    active -> AppColors.accent
                    else -> Color.White
                },
                modifier = Modifier.size(size * 0.46f),
            )
        }
    }
}
