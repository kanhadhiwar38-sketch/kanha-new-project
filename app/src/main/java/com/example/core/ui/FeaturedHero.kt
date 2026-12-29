/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/featured_hero.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.roundToInt

/** Height reserved below the status bar for the floating Home header. */
const val K_HERO_HEADER_ROOM = 58f

/** Space left above the hero artwork card for the floating header. */
fun heroTopReserve(topInsetDp: Float): Dp = max(90f, topInsetDp + K_HERO_HEADER_ROOM).dp

/** Lightweight metadata rendered under the hero title. */
data class HeroMeta(
    val genres: List<String> = emptyList(),
    val episodeCount: Int = 0,
    val year: String? = null,
)

/**
 * Apple-TV+-style cinematic hero: a rounded inset artwork card floating on the
 * page, with a colour-matched top gradient, centred title/logo, uppercase meta line,
 * and Play / My List / Info actions.
 */
@Composable
fun FeaturedHero(
    item: MediaItem,
    inList: Boolean,
    onPlay: () -> Unit,
    onInfo: () -> Unit,
    onToggleList: () -> Unit,
    modifier: Modifier = Modifier,
    metaDeferred: Deferred<HeroMeta?>? = null,
    parallax: Float = 0f,
    kenBurns: Boolean = false,
    backgroundTint: StateFlow<Color?>? = null,
    reading: Boolean = false,
    wrapButton: (@Composable (child: @Composable () -> Unit, onTap: () -> Unit, autofocus: Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value

    val tmdbBanners = remember { mutableStateMapOf<String, String>() }
    val bannerUrl = tmdbBannerFor(item, tmdbBanners)
    val coverUrl = homeHeroArt(item.cover, bannerUrl)

    var artColor by remember(item.sourceId, item.id) { mutableStateOf<Color?>(null) }
    var logoUrl by remember(item.sourceId, item.id, item.titleLogo) { mutableStateOf<String?>(null) }
    var failedLogoUrl by remember(item.sourceId, item.id, item.titleLogo) { mutableStateOf<String?>(null) }

    val tintOverride by backgroundTint?.collectAsState() ?: remember { mutableStateOf(null) }
    val animatedPageBg by animateColorAsState(
        targetValue = tintOverride ?: AppColors.bg,
        animationSpec = tween(durationMillis = ADAPTIVE_COLOUR_DURATION_MS, easing = AdaptiveColourCurve),
        label = "featured_hero_bg",
    )

    LaunchedEffect(item.sourceId, item.id) {
        loadTmdbBanners(
            items = listOf(item),
            cache = tmdbBanners,
            context = context,
            scope = scope,
            isActive = { true },
            onResolved = { id, url -> tmdbBanners[id] = url },
        )
    }

    LaunchedEffect(coverUrl) {
        if (coverUrl.isNullOrEmpty()) return@LaunchedEffect
        val c = PosterPaletteCache.extractDominantColor(context, coverUrl, item.coverHeaders)
        if (c != null) artColor = c
    }

    LaunchedEffect(item.sourceId, item.id, item.titleLogo, failedLogoUrl) {
        val service = sl.getOrNull<TitleLogoService>() ?: return@LaunchedEffect
        val resolved = runCatching {
            val failed = failedLogoUrl
            if (failed == null) service.logoFor(item) else service.fallbackFor(item, failed)
        }.getOrNull()
        if (resolved != null || failedLogoUrl != null) {
            logoUrl = resolved
        }
    }

    val tint = artColor ?: AppColors.surface2
    val decodeW = remember(config.screenWidthDp, density.density) {
        (config.screenWidthDp * density.density).roundToInt().coerceAtLeast(320)
    }
    val decodeH = remember(config.screenHeightDp, density.density) {
        heroCardDecodeHeight(config.screenHeightDp.toFloat(), density.density)
    }
    val effectiveDecode = max(decodeW, decodeH)

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(animatedPageBg),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0.0f to tint.copy(alpha = 0.66f),
                        0.5f to tint.copy(alpha = 0.28f),
                        0.84f to Color(0x000B0B0F),
                        center = Offset.Unspecified,
                    ),
                ),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = 16.dp,
                    top = heroTopReserve(statusTopDp),
                    end = 16.dp,
                    bottom = 40.dp,
                )
                .clip(RoundedCornerShape(28.dp))
                .background(AppColors.surface2),
        ) {
            if (!coverUrl.isNullOrEmpty()) {
                AnimatedContent(
                    targetState = coverUrl,
                    transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
                    label = "hero_cover_crossfade",
                ) { targetUrl ->
                    FocusedHeroImage(
                        url = targetUrl,
                        focusKey = targetUrl,
                        contentDescription = item.title,
                        headers = item.coverHeaders,
                        decodeWidthPx = effectiveDecode.coerceAtMost(K_HERO_DECODE_MAX_WIDTH),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Colour-matched top gradient
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to tint.copy(alpha = 0.72f),
                            0.16f to tint.copy(alpha = 0.34f),
                            0.34f to tint.copy(alpha = 0.08f),
                            0.52f to Color.Transparent,
                        ),
                    ),
            )

            // Bottom fade into current page colour
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.42f to animatedPageBg.copy(alpha = 0f),
                            0.72f to animatedPageBg.copy(alpha = 0.7f),
                            1.0f to animatedPageBg,
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Button, onClick = onInfo),
                    contentAlignment = Alignment.Center,
                ) {
                    val activeLogo = logoUrl
                    var logoError by remember(activeLogo) { mutableStateOf(false) }
                    if (!activeLogo.isNullOrEmpty() && !logoError && activeLogo != failedLogoUrl) {
                        AsyncImage(
                            model = activeLogo,
                            contentDescription = item.title,
                            contentScale = ContentScale.Fit,
                            onState = { state ->
                                if (state is AsyncImagePainter.State.Error) {
                                    if (item.sourceId == TitleLogoService.stremioSourceId) {
                                        failedLogoUrl = activeLogo
                                    } else {
                                        logoError = true
                                    }
                                }
                            },
                            modifier = Modifier
                                .heightIn(max = 96.dp)
                                .widthIn(max = (config.screenWidthDp * 0.78f).dp),
                        )
                    } else {
                        Text(
                            text = item.title,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = AppText.largeTitle.copy(
                                fontSize = 30.sp,
                                lineHeight = (30f * 1.02f).sp,
                                letterSpacing = (-0.6).sp,
                            ),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier.height(18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FeaturedHeroMetaLine(metaDeferred = metaDeferred, reading = reading)
                }
                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val playNode: @Composable () -> Unit = {
                        HeroPlayButton(
                            reading = reading,
                            onClick = onPlay,
                        )
                    }
                    if (wrapButton != null) {
                        wrapButton(playNode, onPlay, true)
                    } else {
                        playNode()
                    }

                    val listNode: @Composable () -> Unit = {
                        HeroCircleActionButton(
                            icon = if (inList) Icons.Rounded.Check else Icons.Rounded.Add,
                            onClick = onToggleList,
                            active = inList,
                            semanticLabel = if (inList) "Remove from My List" else "Add to My List",
                            testTagName = "hero_my_list_button",
                        )
                    }
                    if (wrapButton != null) {
                        wrapButton(listNode, onToggleList, false)
                    } else {
                        listNode()
                    }

                    val infoNode: @Composable () -> Unit = {
                        HeroCircleActionButton(
                            icon = Icons.Outlined.Info,
                            onClick = onInfo,
                            semanticLabel = "Details",
                            testTagName = "hero_details_button",
                        )
                    }
                    if (wrapButton != null) {
                        wrapButton(infoNode, onInfo, false)
                    } else {
                        infoNode()
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedHeroMetaLine(
    metaDeferred: Deferred<HeroMeta?>?,
    reading: Boolean,
) {
    val meta by produceState<HeroMeta?>(initialValue = null, metaDeferred) {
        value = metaDeferred?.let { runCatching { it.await() }.getOrNull() }
    }
    val m = meta ?: return
    val parts = buildList {
        addAll(m.genres.take(3))
        if (m.episodeCount > 1) {
            add("${m.episodeCount} ${if (reading) "Chapters" else "Episodes"}")
        } else if (!m.year.isNullOrEmpty()) {
            add(m.year)
        }
    }
    if (parts.isEmpty()) return
    Text(
        text = parts.joinToString("   ·   ").uppercase(),
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = AppText.caption.copy(
            color = Color.White.copy(alpha = 0.92f),
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.8.sp,
        ),
    )
}

@Composable
private fun HeroPlayButton(
    reading: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .width(138.dp)
            .height(48.dp)
            .testTag("hero_play_button"),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (reading) Icons.Rounded.MenuBook else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = AppColors.bg,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = if (reading) "Read" else "Play",
                style = AppText.button.copy(
                    color = AppColors.bg,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    letterSpacing = (-0.2).sp,
                ),
            )
        }
    }
}

@Composable
private fun HeroCircleActionButton(
    icon: ImageVector,
    onClick: () -> Unit,
    active: Boolean = false,
    semanticLabel: String,
    testTagName: String,
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .semantics { contentDescription = semanticLabel }
            .testTag(testTagName)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(Color.White.copy(alpha = 0.14f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) AppColors.accent else Color.White,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}
