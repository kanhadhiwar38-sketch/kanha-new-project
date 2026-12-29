/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/featured_carousel.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.request.ImageRequest
import com.example.core.models.MediaItem
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

const val K_HERO_HEIGHT_FACTOR = 0.62f
const val K_HERO_HEIGHT_MIN = 380f
const val K_HERO_HEIGHT_MAX = 560f

/** CompositionLocal carrying vertical overscroll pull-to-stretch delta (in dp). */
val LocalHeroPullDp = compositionLocalOf { 0f }

/** Responsive hero height clamped between [K_HERO_HEIGHT_MIN] and [K_HERO_HEIGHT_MAX]. */
@Composable
fun heroHeightFor(): Dp {
    val screenH = LocalConfiguration.current.screenHeightDp.toFloat()
    val pull = LocalHeroPullDp.current
    return ((screenH * K_HERO_HEIGHT_FACTOR).coerceIn(K_HERO_HEIGHT_MIN, K_HERO_HEIGHT_MAX) + pull).dp
}

/** Banner transition styles. */
enum class HeroTransition {
    /** Cross-fade between banners (no horizontal slide). */
    CINEMATIC,

    /** Horizontal slide with depth scale. */
    PARALLAX,
}

/**
 * Auto-rotating, seamlessly-looping hero carousel (up to 6 trending items).
 */
@Composable
fun FeaturedCarousel(
    items: List<MediaItem>,
    inList: (MediaItem) -> Boolean,
    onPlay: (MediaItem) -> Unit,
    onInfo: (MediaItem) -> Unit,
    onToggleList: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    meta: ((MediaItem) -> Deferred<HeroMeta?>?)? = null,
    style: HeroTransition = HeroTransition.PARALLAX,
    reading: Boolean = false,
    isActive: Boolean = true,
    onArtColor: ((Color?) -> Unit)? = null,
    backgroundTint: StateFlow<Color?>? = null,
    paletteLoader: (suspend (Context, String, Map<String, String>?) -> Color?)? = null,
) {
    val heroHeight = heroHeightFor()
    val pages = remember(items) { items.take(6) }
    val count = pages.size
    if (count == 0) {
        Spacer(modifier = modifier.fillMaxWidth().height(heroHeight))
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val preloader = remember { BannerImagePreloader() }
    val tmdbBanners = remember { mutableStateMapOf<String, String>() }

    DisposableEffect(preloader) {
        onDispose { preloader.dispose() }
    }

    val virtualBase = 100_000
    val startIndex = remember(count) { if (count > 1) virtualBase - (virtualBase % count) else 0 }
    var cinematicIndex by remember(pages) { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(initialPage = startIndex, pageCount = { if (count > 1) Int.MAX_VALUE else 1 })

    val realIndex = if (style == HeroTransition.CINEMATIC) {
        ((cinematicIndex % count) + count) % count
    } else {
        pagerState.currentPage % count
    }

    val routeCurrent by AppRouteObserver.isHomeCurrent.collectAsState()
    val shouldAutoAdvance = isActive && routeCurrent && count > 1

    suspend fun syncTint(targetIdx: Int) {
        val cb = onArtColor ?: return
        val item = pages.getOrNull(targetIdx) ?: run {
            cb(null)
            return
        }
        val banner = tmdbBannerFor(item, tmdbBanners)
        val art = homeHeroArt(item.cover, banner)
        if (art.isNullOrEmpty()) {
            cb(null)
            return
        }
        val poster = item.cover?.trim()
        val backdrop = banner?.trim()
        val sampleArt = adaptiveArtUrl(poster, backdrop) ?: art
        val usingBackdrop = poster.isNullOrEmpty() && !backdrop.isNullOrEmpty()
        val sampleUrl = adaptiveSampleUrl(sampleArt, backdrop = usingBackdrop)
        val color = if (paletteLoader != null) {
            paletteLoader.invoke(context, sampleUrl, item.coverHeaders)
        } else {
            PosterPaletteCache.extractAdaptiveColor(context, sampleUrl, item.coverHeaders)
        }
        cb(color)
    }

    LaunchedEffect(pages) {
        loadTmdbBanners(
            items = pages,
            cache = tmdbBanners,
            context = context,
            scope = scope,
            isActive = { true },
            onResolved = { id, url -> tmdbBanners[id] = url },
        )
    }

    LaunchedEffect(realIndex, pages, tmdbBanners[pages[realIndex].id]) {
        syncTint(realIndex)
    }

    LaunchedEffect(shouldAutoAdvance, style, count) {
        if (!shouldAutoAdvance) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            if (style == HeroTransition.CINEMATIC) {
                cinematicIndex++
            } else {
                val next = pagerState.currentPage + 1
                pagerState.animateScrollToPage(next, animationSpec = tween(durationMillis = 750))
            }
        }
    }

    LaunchedEffect(shouldAutoAdvance, realIndex, pages) {
        if (!shouldAutoAdvance) return@LaunchedEffect
        val decodeW = (config.screenWidthDp * density.density).roundToInt().coerceAtLeast(320)
        val decodeH = heroCardDecodeHeight(config.screenHeightDp.toFloat(), density.density)
        val maxDim = maxOf(decodeW, decodeH).coerceAtMost(K_HERO_DECODE_MAX_WIDTH)
        preloader.warm(
            context = context,
            scope = scope,
            items = pages,
            index = realIndex,
            artwork = { item ->
                val url = homeHeroArt(item.cover, tmdbBannerFor(item, tmdbBanners))
                if (url.isNullOrEmpty()) {
                    null
                } else {
                    ImageRequest.Builder(nativeCoverRequest(context, url, item.coverHeaders, crossfade = false))
                        .size(maxDim)
                        .build()
                }
            },
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heroHeight)
            .testTag("featured_carousel"),
    ) {
        if (style == HeroTransition.CINEMATIC) {
            var dragDelta by remember { mutableStateOf(0f) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(count) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragDelta = 0f },
                            onHorizontalDrag = { _, dragAmount -> dragDelta += dragAmount },
                            onDragEnd = {
                                if (dragDelta < -60f) {
                                    cinematicIndex++
                                } else if (dragDelta > 60f) {
                                    cinematicIndex--
                                }
                            },
                        )
                    },
            ) {
                AnimatedContent(
                    targetState = realIndex,
                    transitionSpec = { fadeIn(tween(650)) togetherWith fadeOut(tween(650)) },
                    label = "carousel_cinematic_switch",
                ) { idx ->
                    val item = pages[idx]
                    FeaturedHero(
                        item = item,
                        inList = inList(item),
                        onPlay = { onPlay(item) },
                        onInfo = { onInfo(item) },
                        onToggleList = { onToggleList(item) },
                        metaDeferred = meta?.invoke(item),
                        reading = reading,
                        backgroundTint = backgroundTint,
                    )
                }
            }
        } else {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                    .coerceIn(-1f, 1f)
                val scale = (1f - abs(pageOffset) * 0.06f).coerceIn(0.94f, 1f)
                val item = pages[page % count]
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
                ) {
                    FeaturedHero(
                        item = item,
                        inList = inList(item),
                        onPlay = { onPlay(item) },
                        onInfo = { onInfo(item) },
                        onToggleList = { onToggleList(item) },
                        metaDeferred = meta?.invoke(item),
                        parallax = pageOffset,
                        reading = reading,
                        backgroundTint = backgroundTint,
                    )
                }
            }
        }

        if (count > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .semantics { contentDescription = "${realIndex + 1} / $count" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(count) { i ->
                    val active = i == realIndex
                    val dotW by animateDpAsState(
                        targetValue = if (active) 20.dp else 6.dp,
                        animationSpec = tween(250),
                        label = "carousel_dot_w",
                    )
                    val dotColor by animateColorAsState(
                        targetValue = Color.White.copy(alpha = if (active) 1f else 0.35f),
                        animationSpec = tween(250),
                        label = "carousel_dot_color",
                    )
                    Box(
                        modifier = Modifier
                            .width(dotW)
                            .height(6.dp)
                            .background(dotColor, RoundedCornerShape(3.dp)),
                    )
                }
            }
        }
    }
}
