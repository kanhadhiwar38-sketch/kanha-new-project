/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/featured_banner_panels.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.core.models.MediaItem
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val PANELS_TILT_DEG = -0.004f * 360f

/**
 * The "Panels" Home banner: a tilted manga spread with one primary inked panel
 * and up to two smaller upcoming panels beside it.
 */
@Composable
fun FeaturedBannerPanels(
    items: List<MediaItem>,
    inList: (MediaItem) -> Boolean,
    onPlay: (MediaItem) -> Unit,
    onInfo: (MediaItem) -> Unit,
    onToggleList: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    meta: ((MediaItem) -> Deferred<HeroMeta?>?)? = null,
    reading: Boolean = false,
    isActive: Boolean = true,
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
    val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value
    val preloader = remember { BannerImagePreloader() }
    val tmdbBanners = remember { mutableStateMapOf<String, String>() }

    DisposableEffect(preloader) {
        onDispose { preloader.dispose() }
    }

    var index by remember(pages) { mutableIntStateOf(0) }
    val routeCurrent by AppRouteObserver.isHomeCurrent.collectAsState()
    val isVisible = isActive && routeCurrent

    fun at(offset: Int): MediaItem = pages[(index + offset) % pages.size]
    fun artFor(item: MediaItem): String? = tmdbBannerFor(item, tmdbBanners) ?: item.cover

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

    LaunchedEffect(isVisible, pages.size) {
        if (!isVisible || pages.size < 2) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            index = (index + 1) % pages.size
        }
    }

    LaunchedEffect(index, pages, isVisible) {
        if (!isVisible) return@LaunchedEffect
        val decodeW = (config.screenWidthDp * density.density * 0.7f).roundToInt().coerceAtLeast(240)
        preloader.warm(
            context = context,
            scope = scope,
            items = pages,
            index = index,
            artwork = { item ->
                val url = artFor(item)
                if (url.isNullOrEmpty()) {
                    null
                } else {
                    ImageRequest.Builder(nativeCoverRequest(context, url, item.coverHeaders, crossfade = false))
                        .size(decodeW)
                        .build()
                }
            },
        )
    }

    val topReserve = heroTopReserve(statusTopDp)
    val sides = (pages.size - 1).coerceIn(0, 2)
    var dragDelta = remember { 0f }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(AppColors.bg)
            .testTag("featured_banner_panels")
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
        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(modifier = Modifier.height(topReserve + 6.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 15.dp, vertical = 4.dp)
                    .graphicsLayer { rotationZ = PANELS_TILT_DEG },
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    val mainItem = at(0)
                    InkedPanel(
                        leanRight = true,
                        onTap = { onInfo(mainItem) },
                        modifier = Modifier
                            .weight(172f)
                            .fillMaxHeight(),
                    ) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val wide = maxWidth >= maxHeight
                            val coverUrl = if (wide) {
                                artFor(mainItem)
                            } else {
                                mainItem.cover ?: tmdbBannerFor(mainItem, tmdbBanners)
                            }
                            PanelCover(
                                url = coverUrl,
                                headers = mainItem.coverHeaders,
                                contentDescription = mainItem.title,
                                wide = wide,
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.44f to Color.Transparent,
                                            1.0f to Color(0xBC000000),
                                        ),
                                    ),
                            )

                            // Manga caption box (#1 TRENDING)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(top = 10.dp)
                                    .background(Color.White)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "#${index + 1} Trending".uppercase(),
                                    style = AppText.caption.copy(
                                        color = AppColors.bg,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 1.5.sp,
                                    ),
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 70.dp, bottom = 14.dp),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                BannerTitleLogo(
                                    item = mainItem,
                                    maxHeight = 26.dp,
                                    maxWidthFactor = 0.34f,
                                    align = TextAlign.Start,
                                    fontSizeSp = 16f,
                                    onTap = { onInfo(mainItem) },
                                )
                                Spacer(modifier = Modifier.height(7.dp))
                                BannerMetaLine(
                                    metaDeferred = meta?.invoke(mainItem),
                                    reading = reading,
                                    align = TextAlign.Start,
                                    compact = true,
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 2.dp, end = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                BannerCircleButton(
                                    icon = Icons.Outlined.Info,
                                    size = 32.dp,
                                    onTap = { onInfo(mainItem) },
                                    semanticLabel = "Details",
                                )
                                val listed = inList(mainItem)
                                BannerCircleButton(
                                    icon = if (listed) Icons.Rounded.Check else Icons.Rounded.Add,
                                    active = listed,
                                    size = 32.dp,
                                    onTap = { onToggleList(mainItem) },
                                    semanticLabel = if (listed) "Remove from My List" else "Add to My List",
                                )
                            }

                            BannerCircleButton(
                                icon = if (reading) Icons.Rounded.MenuBook else Icons.Rounded.PlayArrow,
                                size = 44.dp,
                                filled = true,
                                onTap = { onPlay(mainItem) },
                                semanticLabel = if (reading) "Read" else "Play",
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 10.dp, bottom = 6.dp)
                                    .testTag("banner_panel_play"),
                            )
                        }
                    }

                    if (sides > 0) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Column(
                            modifier = Modifier
                                .weight(100f)
                                .fillMaxHeight(),
                        ) {
                            val side1 = at(1)
                            InkedPanel(
                                leanRight = false,
                                onTap = { index = (index + 1) % pages.size },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .testTag("banner_side_panel_1"),
                            ) {
                                PanelCover(
                                    url = side1.cover ?: tmdbBannerFor(side1, tmdbBanners),
                                    headers = side1.coverHeaders,
                                    contentDescription = side1.title,
                                    wide = false,
                                )
                            }
                            if (sides > 1) {
                                Spacer(modifier = Modifier.height(5.dp))
                                val side2 = at(2)
                                InkedPanel(
                                    leanRight = false,
                                    onTap = { index = (index + 2) % pages.size },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .testTag("banner_side_panel_2"),
                                ) {
                                    PanelCover(
                                        url = side2.cover ?: tmdbBannerFor(side2, tmdbBanners),
                                        headers = side2.coverHeaders,
                                        contentDescription = side2.title,
                                        wide = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PanelCover(
    url: String?,
    headers: Map<String, String>?,
    contentDescription: String?,
    wide: Boolean,
) {
    if (url.isNullOrEmpty()) {
        Box(modifier = Modifier.fillMaxSize().background(AppColors.surface2))
        return
    }
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val memW = (config.screenWidthDp * density.density * if (wide) 0.7f else 0.35f)
        .roundToInt()
        .coerceAtLeast(160)

    AnimatedContent(
        targetState = url,
        transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(420)) },
        label = "panel_cover_switch",
    ) { activeUrl ->
        val req = remember(activeUrl, headers, memW) {
            ImageRequest.Builder(nativeCoverRequest(context, activeUrl, headers, crossfade = true))
                .size(memW)
                .build()
        }
        AsyncImage(
            model = req,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(0f, -1f),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private class PanelTrapezoidShape(private val leanRight: Boolean) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Generic(buildPanelPath(size, leanRight))
}

private fun buildPanelPath(size: Size, leanRight: Boolean): Path = Path().apply {
    if (leanRight) {
        moveTo(0f, 0f)
        lineTo(size.width, 0f)
        lineTo(size.width * 0.955f, size.height)
        lineTo(0f, size.height)
    } else {
        moveTo(size.width * 0.055f, 0f)
        lineTo(size.width, 0f)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
    }
    close()
}

@Composable
private fun InkedPanel(
    leanRight: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = remember(leanRight) { PanelTrapezoidShape(leanRight) }
    val strokePx = with(LocalDensity.current) { 1.5.dp.toPx() }
    val strokeColor = Color.White.copy(alpha = 0.88f)

    Box(
        modifier = modifier
            .clip(shape)
            .background(AppColors.surface2)
            .clickable(role = Role.Button, onClick = onTap)
            .drawWithContent {
                drawContent()
                drawPath(
                    path = buildPanelPath(size, leanRight),
                    color = strokeColor,
                    style = Stroke(width = strokePx),
                )
            },
    ) {
        content()
    }
}
