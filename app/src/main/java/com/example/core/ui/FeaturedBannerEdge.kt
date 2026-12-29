/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/featured_banner_edge.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.request.ImageRequest
import com.example.core.models.MediaItem
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * Full-bleed Home banner with centred title art and a primary "View Details" CTA.
 */
@Composable
fun FeaturedBannerEdge(
    items: List<MediaItem>,
    onInfo: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    meta: ((MediaItem) -> Deferred<HeroMeta?>?)? = null,
    reading: Boolean = false,
    isActive: Boolean = true,
    onArtColor: ((Color?) -> Unit)? = null,
    backgroundTint: StateFlow<Color?>? = null,
    paletteLoader: (suspend (Context, String, Map<String, String>?) -> Color?)? = null,
) {
    val height = heroHeightFor()
    val pages = remember(items) { items.take(6) }
    if (pages.isEmpty()) {
        Spacer(modifier = modifier.fillMaxWidth().height(height))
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

    var index by remember(pages) { mutableIntStateOf(0) }
    val routeCurrent by AppRouteObserver.isHomeCurrent.collectAsState()
    val isVisible = isActive && routeCurrent

    val tintOverride by backgroundTint?.collectAsState() ?: remember { mutableStateOf(null) }
    val pageColor by animateColorAsState(
        targetValue = tintOverride ?: AppColors.bg,
        animationSpec = tween(durationMillis = ADAPTIVE_COLOUR_DURATION_MS, easing = AdaptiveColourCurve),
        label = "edge_banner_page_color",
    )

    suspend fun syncTint(targetIndex: Int) {
        if (!isVisible) return
        val cb = onArtColor ?: return
        val item = pages.getOrNull(targetIndex) ?: run {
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

    // Warm every page's title logo up front so the logo is already resolved
    // when its page becomes current — no text-to-logo swap mid-transition.
    LaunchedEffect(pages) {
        com.example.core.di.sl
            .getOrNull<com.example.core.metadata.TitleLogoService>()
            ?.prefetch(pages)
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

    LaunchedEffect(isVisible, index, pages, tmdbBanners[pages[index].id]) {
        syncTint(index)
    }

    LaunchedEffect(isVisible, pages.size) {
        if (!isVisible || pages.size < 2) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            index = (index + 1) % pages.size
        }
    }

    LaunchedEffect(isVisible, index, pages) {
        if (!isVisible) return@LaunchedEffect
        val decodeW = (config.screenWidthDp * density.density).roundToInt().coerceAtLeast(320)
        val decodeH = heroCardDecodeHeight(config.screenHeightDp.toFloat(), density.density)
        val maxDim = maxOf(decodeW, decodeH).coerceAtMost(K_HERO_DECODE_MAX_WIDTH)
        preloader.warm(
            context = context,
            scope = scope,
            items = pages,
            index = index,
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

    val currentItem = pages[index]
    var dragDelta by remember { mutableStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .testTag("featured_edge_banner")
            .pointerInput(pages.size) {
                detectHorizontalDragGestures(
                    onDragStart = { dragDelta = 0f },
                    onHorizontalDrag = { _, amount -> dragDelta += amount },
                    onDragEnd = {
                        if (dragDelta < -60f) {
                            index = (index + 1) % pages.size
                        } else if (dragDelta > 60f) {
                            index = (index - 1 + pages.size) % pages.size
                        }
                    },
                )
            },
    ) {
        AnimatedContent(
            targetState = currentItem,
            transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(350)) },
            contentKey = { it.id },
            label = "edge_banner_art",
        ) { item ->
            val artUrl = homeHeroArt(item.cover, tmdbBannerFor(item, tmdbBanners))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF473958), Color(0xFF15151D)),
                        ),
                    ),
            ) {
                if (!artUrl.isNullOrEmpty()) {
                    val decodeW = (config.screenWidthDp * density.density).roundToInt().coerceAtLeast(320)
                    val decodeH = heroCardDecodeHeight(config.screenHeightDp.toFloat(), density.density)
                    FocusedHeroImage(
                        url = artUrl,
                        focusKey = artUrl,
                        contentDescription = item.title,
                        headers = item.coverHeaders,
                        decodeWidthPx = maxOf(decodeW, decodeH).coerceAtMost(K_HERO_DECODE_MAX_WIDTH),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Scrim melting into current background tint
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("edge_banner_scrim")
                .background(
                    if (backgroundTint == null) {
                        Brush.verticalGradient(
                            0.0f to Color(0x66000000),
                            0.28f to Color(0x33000000),
                            0.74f to Color(0xCC0B0B0F),
                            1.0f to pageColor,
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to pageColor.copy(alpha = 0.02f),
                            0.28f to pageColor.copy(alpha = 0.12f),
                            0.74f to pageColor.copy(alpha = 0.34f),
                            1.0f to pageColor,
                        )
                    },
                ),
        )

        AnimatedContent(
            targetState = currentItem,
            // Fade-through: the outgoing title/button is gone (120ms) before
            // the incoming one fades in, so two titles/buttons never overlap
            // as a double exposure the way the old 650ms crossfade did.
            transitionSpec = {
                fadeIn(tween(300, delayMillis = 120)) togetherWith fadeOut(tween(120))
            },
            contentKey = { it.id },
            modifier = Modifier.align(Alignment.BottomCenter),
            label = "edge_banner_content",
        ) { item ->
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.97f else 1f,
                animationSpec = tween(120),
                label = "edge_cta_scale",
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BannerTitleLogo(
                    item = item,
                    maxHeight = 84.dp,
                    maxWidthFactor = 0.78f,
                    fontSizeSp = 30f,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier.height(18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BannerMetaLine(
                        metaDeferred = meta?.invoke(item),
                        reading = reading,
                    )
                }
                Spacer(modifier = Modifier.height(22.dp))
                Surface(
                    onClick = { onInfo(item) },
                    interactionSource = interactionSource,
                    color = Color.White,
                    shadowElevation = 6.dp,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .width(148.dp)
                        .height(48.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .testTag("edge_banner_view_button"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = "View Details",
                            style = AppText.button.copy(
                                color = AppColors.bg,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                }
            }
        }

        if (pages.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
                    .semantics { contentDescription = "${index + 1} / ${pages.size}" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pages.size) { i ->
                    val active = i == index
                    val dotW by animateDpAsState(
                        targetValue = if (active) 20.dp else 6.dp,
                        animationSpec = tween(250),
                        label = "edge_dot_w",
                    )
                    val dotColor by animateColorAsState(
                        targetValue = Color.White.copy(alpha = if (active) 1f else 0.55f),
                        animationSpec = tween(250),
                        label = "edge_dot_color",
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
