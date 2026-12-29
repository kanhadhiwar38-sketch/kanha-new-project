/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/home_screen_tv_backdrop.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.core.di.sl
import com.example.core.metadata.TitleLogoService
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.tvArtUrl
import com.example.core.ui.nativeCoverModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Extra copy loaded for a TV backdrop title when its row item carries none.
 */
data class TvBackdropMeta(
    val genres: List<String> = emptyList(),
    val year: String? = null,
    val description: String? = null,
)

private val HtmlBrRegex = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val HtmlTagRegex = Regex("<[^>]*>")
private val WhitespaceRegex = Regex("\\s+")

const val TV_BACKDROP_BLEED_DP = 24f
const val TV_BACKDROP_ROW_TITLE_BAND_DP = 46f

/**
 * The top stage on TV: fades the focused title's artwork behind the top-right
 * corner while pinning the focused title's copy at top-left and the rows below.
 */
@Composable
fun TvBackdropStage(
    focused: StateFlow<MediaItem?>,
    fallback: MediaItem?,
    active: Boolean,
    metaOf: suspend (MediaItem) -> TvBackdropMeta?,
    header: @Composable () -> Unit,
    rows: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    infoBuilder: (@Composable (MediaItem, String?) -> Unit)? = null,
    band: (@Composable () -> Unit)? = null,
) {
    val focusedItem by focused.collectAsState()
    var settledItem by remember { mutableStateOf(focusedItem ?: fallback) }
    var bannerUrl by remember { mutableStateOf<String?>(null) }
    var logoUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(focusedItem, fallback) {
        val candidate = focusedItem ?: fallback
        if (focusedItem != null) {
            delay(300L)
        }
        if (candidate != null && candidate.url != settledItem?.url) {
            settledItem = candidate
            bannerUrl = null
            logoUrl = sl.getOrNull<TitleLogoService>()?.cachedLogoFor(candidate)
        } else if (settledItem == null && fallback != null) {
            settledItem = fallback
            bannerUrl = null
            logoUrl = sl.getOrNull<TitleLogoService>()?.cachedLogoFor(fallback)
        }
    }

    val currentItem = settledItem
    LaunchedEffect(currentItem?.url, active) {
        if (!active || currentItem == null) return@LaunchedEffect
        val logos = sl.getOrNull<TitleLogoService>() ?: return@LaunchedEffect
        try {
            coroutineScope {
                val logoDeferred = async { logos.logoFor(currentItem) }
                val bannerDeferred = async { logos.bannerFor(currentItem) }
                val l = logoDeferred.await()
                val b = bannerDeferred.await()
                logoUrl = l ?: logoUrl
                bannerUrl = b
            }
        } catch (_: Throwable) {
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.bg),
    ) {
        val w = maxWidth
        val h = maxHeight
        val rowsTop = h * 0.52f
        val infoTop = 30.dp
        val density = LocalDensity.current
        val context = LocalContext.current

        val wide = currentItem?.let { bannerUrl ?: it.banner ?: it.landscapePoster }
        val coverOnly = currentItem != null && wide.isNullOrEmpty()
        val art = if (coverOnly) currentItem?.cover else wide

        val artWidthDp = w * 0.75f + TV_BACKDROP_BLEED_DP.dp
        val artHeightDp = h * 0.72f + TV_BACKDROP_BLEED_DP.dp
        val memHPx = with(density) { artHeightDp.toPx().toInt().coerceAtLeast(100) }
        val widthPx = with(density) { artWidthDp.toPx() }
        val artEdgeStop = ((w.value * 0.25f) / (w.value + TV_BACKDROP_BLEED_DP) + 0.01f)
            .coerceIn(0f, 0.55f)

        // Top-right backdrop image with 450ms crossfade
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = TV_BACKDROP_BLEED_DP.dp, y = (-TV_BACKDROP_BLEED_DP).dp)
                .width(artWidthDp)
                .height(artHeightDp),
        ) {
            Crossfade(
                targetState = art,
                animationSpec = tween(durationMillis = 450),
                label = "tv_backdrop_art",
            ) { url ->
                if (url.isNullOrEmpty() || currentItem == null) {
                    Box(modifier = Modifier.fillMaxSize())
                } else {
                    val sized = tvArtUrl(url, if (coverOnly) 100.0 else widthPx.toDouble())
                    val req = remember(sized, currentItem.coverHeaders, coverOnly, memHPx) {
                        ImageRequest.Builder(context)
                            .data(nativeCoverModel(sized, currentItem.coverHeaders))
                            .size(width = if (coverOnly) 96 else (widthPx.toInt().coerceAtLeast(320)), height = if (coverOnly) 28 else memHPx)
                            .crossfade(false)
                            .build()
                    }
                    SubcomposeAsyncImage(
                        model = req,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = BiasAlignment(0f, -1f),
                        filterQuality = FilterQuality.Medium,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (coverOnly) 0.55f else 1f),
                    )
                }
            }
        }

        // Left-to-right scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to AppColors.bg,
                        artEdgeStop to AppColors.bg,
                        (artEdgeStop + 0.10f).coerceAtMost(0.65f) to AppColors.bg.copy(alpha = 0.82f),
                        0.66f to Color.Transparent,
                    ),
                ),
        )

        // Top-to-bottom scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.30f to Color.Transparent,
                        0.62f to AppColors.bg.copy(alpha = 0.95f),
                        0.75f to AppColors.bg,
                    ),
                ),
        )

        // Top-left title info block
        if (currentItem != null) {
            val infoHeight = (rowsTop - infoTop - TV_BACKDROP_ROW_TITLE_BAND_DP.dp).coerceAtLeast(48.dp)
            Box(
                modifier = Modifier
                    .padding(start = 24.dp, top = infoTop)
                    .width(w * 0.46f)
                    .height(infoHeight),
            ) {
                AnimatedContent(
                    targetState = currentItem,
                    transitionSpec = {
                        fadeIn(tween(300)) togetherWith fadeOut(tween(200))
                    },
                    contentKey = { it.url },
                    label = "tv_backdrop_info",
                ) { item ->
                    if (infoBuilder != null) {
                        infoBuilder(item, logoUrl)
                    } else {
                        TvBackdropInfo(
                            item = item,
                            logoUrl = logoUrl,
                            metaLoader = { metaOf(item) },
                        )
                    }
                }
            }
        }

        // Optional filter band directly above rows
        if (band != null) {
            Box(
                modifier = Modifier
                    .padding(top = (rowsTop - TV_BACKDROP_ROW_TITLE_BAND_DP.dp).coerceAtLeast(0.dp))
                    .fillMaxWidth()
                    .height(TV_BACKDROP_ROW_TITLE_BAND_DP.dp),
            ) {
                band()
            }
        }

        // Bottom rows region
        Box(
            modifier = Modifier
                .padding(top = rowsTop)
                .fillMaxSize()
                .clipToBounds(),
        ) {
            rows()
        }

        // Header toolbar above everything
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
        ) {
            header()
        }
    }
}

/**
 * The top-left copy for one TV backdrop title: logo or title, meta line,
 * optional extra row, and adaptive-height synopsis.
 */
@Composable
fun TvBackdropInfo(
    item: MediaItem,
    logoUrl: String?,
    metaLoader: suspend () -> TvBackdropMeta?,
    modifier: Modifier = Modifier,
    initialMeta: TvBackdropMeta? = null,
    metaLine: String? = null,
    extra: (@Composable () -> Unit)? = null,
    maxSynopsisLines: Int = 4,
) {
    var meta by remember(item.url, initialMeta) { mutableStateOf(initialMeta) }
    LaunchedEffect(item.url) {
        val loaded = runCatching { metaLoader() }.getOrNull()
        if (loaded != null) meta = loaded
    }

    val typeLabel = when (item.type) {
        ProviderType.ANIME -> "Anime"
        ProviderType.MOVIE -> if (item.tmdbIsTv) "Series" else "Movie"
        else -> ""
    }
    val genres = meta?.genres?.takeIf { it.isNotEmpty() } ?: item.genres
    val parts = buildList {
        if (metaLine != null) {
            add(metaLine)
        } else {
            if (typeLabel.isNotEmpty()) add(typeLabel)
            addAll(genres.take(2))
            val yr = meta?.year
            if (!yr.isNullOrEmpty()) add(yr)
        }
    }
    val desc = meta?.description
        ?.replace(HtmlBrRegex, " ")
        ?.replace(HtmlTagRegex, "")
        ?.replace(WhitespaceRegex, " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    Column(modifier = modifier.fillMaxHeight()) {
        Box(
            contentAlignment = Alignment.BottomStart,
            modifier = Modifier.heightIn(max = 62.dp).widthIn(max = 300.dp),
        ) {
            if (!logoUrl.isNullOrEmpty()) {
                SubcomposeAsyncImage(
                    model = logoUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    loading = { BackdropTitleText(item.title) },
                    error = { BackdropTitleText(item.title) },
                    modifier = Modifier.heightIn(max = 62.dp).widthIn(max = 300.dp),
                )
            } else {
                BackdropTitleText(item.title)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString("  •  "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = AppColors.textSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (item.score != null) {
                if (parts.isNotEmpty()) Spacer(modifier = Modifier.width(12.dp))
                TvScoreChip(score = item.score!!)
            }
        }

        if (extra != null) {
            Spacer(modifier = Modifier.height(10.dp))
            extra()
        }

        if (desc != null && maxSynopsisLines > 0) {
            Spacer(modifier = Modifier.height(10.dp))
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val lineHeightDp = 14f * 1.45f
                val fittingLines = (maxHeight.value / lineHeightDp).toInt().coerceIn(0, maxSynopsisLines)
                if (fittingLines > 0) {
                    Text(
                        text = desc,
                        maxLines = fittingLines,
                        overflow = TextOverflow.Ellipsis,
                        color = Color(0xDBFFFFFF),
                        fontSize = 14.sp,
                        lineHeight = (14f * 1.45f).sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun BackdropTitleText(title: String) {
    Text(
        text = title,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = AppText.largeTitle.copy(
            fontSize = 32.sp,
            lineHeight = (32f * 1.05f).sp,
            letterSpacing = (-0.6).sp,
            fontWeight = FontWeight.ExtraBold,
        ),
    )
}

@Composable
internal fun TvScoreChip(score: Int) {
    Box(
        modifier = Modifier
            .background(Color(0xFFF5C518), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = String.format(Locale.US, "%.1f", score / 10.0),
            color = Color.Black,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}
