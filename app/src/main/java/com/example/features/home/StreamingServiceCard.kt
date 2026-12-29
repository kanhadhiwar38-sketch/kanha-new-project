/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/streaming_service_card.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.metadata.StreamingService
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable

/**
 * Wide brand tile for one TMDB streaming service. The card background matches
 * the logo's sampled edge tint so the mark and tile blend seamlessly.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StreamingServiceCard(
    service: StreamingService,
    width: Dp,
    height: Dp,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    autofocus: Boolean = false,
) {
    val context = LocalContext.current
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    val url = service.logoUrl

    var tint by remember(url) {
        mutableStateOf(url?.let { StreamingLogoTint.cached(it) })
    }
    var ready by remember(url) {
        mutableStateOf(url == null || StreamingLogoTint.isKnown(url))
    }

    LaunchedEffect(url) {
        if (url == null || ready) return@LaunchedEffect
        tint = StreamingLogoTint.of(context, url)
        ready = true
    }

    val revealAlpha by animateFloatAsState(
        targetValue = if (ready) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "streaming_card_reveal",
    )

    if (isTv) {
        TvFocusable(
            onTap = onTap,
            onLongPress = onLongPress,
            autofocus = autofocus,
            variant = TvFocusVariant.FLOAT,
            scale = 1.06f,
            borderRadius = 18.dp,
            semanticLabel = service.name,
            modifier = modifier.testTag("tv_service_rail_${service.id}"),
        ) { focused ->
            StreamingCardBody(
                service = service,
                tint = tint,
                width = width,
                height = height,
                highlighted = focused,
                modifier = Modifier.alpha(revealAlpha),
            )
        }
    } else {
        StreamingCardBody(
            service = service,
            tint = tint,
            width = width,
            height = height,
            highlighted = false,
            modifier = modifier
                .alpha(revealAlpha)
                .semantics {
                    contentDescription = service.name
                    role = Role.Button
                }
                .combinedClickable(
                    onClick = onTap,
                    onLongClick = onLongPress,
                )
                .testTag("streaming_service_card_${service.id}"),
        )
    }
}

@Composable
private fun StreamingCardBody(
    service: StreamingService,
    tint: StreamingTint?,
    width: Dp,
    height: Dp,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(18.dp)
    val bgModifier = if (tint == null) {
        Modifier.background(AppColors.surface2, shape)
    } else {
        val brush = if (tint.vertical) {
            Brush.verticalGradient(listOf(tint.start, tint.end))
        } else {
            Brush.horizontalGradient(listOf(tint.start, tint.end))
        }
        Modifier.background(brush, shape)
    }
    val borderMod = if (highlighted) {
        Modifier.border(2.dp, AppColors.accent, shape)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(shape)
            .then(bgModifier)
            .then(borderMod),
        contentAlignment = Alignment.Center,
    ) {
        val logo = service.logoUrl
        if (logo.isNullOrEmpty()) {
            StreamingCardFallback(name = service.name)
        } else {
            SubcomposeAsyncImage(
                model = remember(logo) {
                    ImageRequest.Builder(context)
                        .data(logo)
                        .crossfade(false)
                        .build()
                },
                contentDescription = service.name,
                contentScale = ContentScale.Fit,
                error = { StreamingCardFallback(name = service.name) },
                modifier = Modifier.height(height * (tint?.contentScale ?: 1.0f)),
            )
        }
    }
}

@Composable
private fun StreamingCardFallback(name: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.surface2)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = AppText.caption.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}
