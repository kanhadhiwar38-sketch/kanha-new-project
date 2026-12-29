/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_poster_tile.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.di.sl
import com.example.core.models.MediaItem
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.PosterCardLayout
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.stremio.stremioPosterAspect
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/**
 * UI seam for `PosterCard` / `PosterCardTitle` from `lib/core/ui/poster_card.dart`,
 * allowing `core/ui` to supply the full shared card implementation while
 * keeping a clean Compose fallback until `core/ui` is wired.
 */
object TvPosterTileHooks {
    var renderPosterCard: (@Composable (TvPosterTileData, Dp, Boolean) -> Unit)? = null
    var renderPosterTitle: (@Composable (String, MediaItem?, Dp) -> Unit)? = null
    var posterTitleInsideResolver: ((Boolean, MediaItem?) -> Boolean)? = null
}

data class TvPosterTileData(
    val title: String,
    val imageUrl: String? = null,
    val wideImageUrl: String? = null,
    val headers: Map<String, String>? = null,
    val tags: List<String> = emptyList(),
    val qualityBadge: String? = null,
    val dubBadge: String? = null,
    val topLeftBadge: String? = null,
    val scoreBadge: Int? = null,
    val genres: List<String> = emptyList(),
    val isAdult: Boolean = false,
    val progressBadge: String? = null,
    val topRightBadge: (@Composable () -> Unit)? = null,
    val logoItem: MediaItem? = null,
    val surface: CustomPosterSurface? = null,
)

/**
 * Shared TV grid tile. Title placement and artwork follow poster settings;
 * focus remains on the artwork itself.
 */
@Composable
fun TvPosterTile(
    title: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    wideImageUrl: String? = null,
    headers: Map<String, String>? = null,
    tags: List<String> = emptyList(),
    qualityBadge: String? = null,
    dubBadge: String? = null,
    topLeftBadge: String? = null,
    scoreBadge: Int? = null,
    genres: List<String> = emptyList(),
    isAdult: Boolean = false,
    progressBadge: String? = null,
    topRightBadge: (@Composable () -> Unit)? = null,
    logoItem: MediaItem? = null,
    surface: CustomPosterSurface? = null,
    onLongPress: (() -> Unit)? = null,
    autofocus: Boolean = false,
) {
    val defaultWide = sl.getOrNull<PlaybackPrefs>()?.posterCardLayout == PosterCardLayout.WIDE
    val aspect = logoItem?.let { stremioPosterAspect(it, landscape = defaultWide) }?.toFloat()
    val wide = if (aspect == null) defaultWide else aspect > 1f
    val titleInside = TvPosterTileHooks.posterTitleInsideResolver?.invoke(wide, logoItem) ?: false

    val tileData = TvPosterTileData(
        title = title,
        imageUrl = imageUrl,
        wideImageUrl = wideImageUrl,
        headers = headers,
        tags = tags,
        qualityBadge = qualityBadge,
        dubBadge = dubBadge,
        topLeftBadge = topLeftBadge,
        scoreBadge = scoreBadge,
        genres = genres,
        isAdult = isAdult,
        progressBadge = progressBadge,
        topRightBadge = topRightBadge,
        logoItem = logoItem,
        surface = surface,
    )

    BoxWithConstraints(modifier = modifier) {
        val tileMaxWidth = maxWidth
        val maxPosterHeight = if (logoItem?.sourceId == "stremio" && !titleInside && maxHeight != Dp.Infinity) {
            (maxHeight - 28.dp).coerceAtLeast(0.dp)
        } else {
            Dp.Infinity
        }

        Column(
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start,
        ) {
            val posterModifier = if (maxPosterHeight != Dp.Infinity) {
                Modifier.heightIn(max = maxPosterHeight)
            } else {
                Modifier
            }
            Box(
                modifier = posterModifier.aspectRatio(aspect ?: if (wide) 16f / 9f else 2f / 3f),
            ) {
                TvFocusable(
                    autofocus = autofocus,
                    variant = TvFocusVariant.FLOAT,
                    scale = 1.04f,
                    borderRadius = 12.dp,
                    onTap = onTap,
                    onLongPress = onLongPress,
                    semanticLabel = title,
                    testTag = "tv_poster_tile",
                    modifier = Modifier.fillMaxSize(),
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val hook = TvPosterTileHooks.renderPosterCard
                        if (hook != null) {
                            hook(tileData, maxWidth, wide)
                        } else {
                            DefaultTvPosterCard(
                                data = tileData,
                                wide = wide,
                                titleInside = titleInside,
                            )
                        }
                    }
                }
            }

            if (!titleInside) {
                Spacer(modifier = Modifier.height(8.dp))
                Box(modifier = Modifier.clearAndSetSemantics { }) {
                    val titleHook = TvPosterTileHooks.renderPosterTitle
                    if (titleHook != null) {
                        titleHook(title, logoItem, tileMaxWidth)
                    } else {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = AppText.caption.copy(
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DefaultTvPosterCard(
    data: TvPosterTileData,
    wide: Boolean,
    titleInside: Boolean,
) {
    val artUrl = (if (wide) data.wideImageUrl ?: data.imageUrl else data.imageUrl ?: data.wideImageUrl)
        ?.takeIf { it.isNotBlank() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.surface),
    ) {
        if (artUrl != null) {
            AsyncImage(
                model = artUrl,
                contentDescription = data.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (data.topRightBadge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            ) {
                data.topRightBadge.invoke()
            }
        } else if (data.qualityBadge != null) {
            Text(
                text = data.qualityBadge,
                style = AppText.caption.copy(color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (data.topLeftBadge != null) {
            Text(
                text = data.topLeftBadge,
                style = AppText.caption.copy(color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(AppColors.accent.copy(alpha = 0.9f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (titleInside) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to AppColors.scrimStart,
                        ),
                    )
                    .padding(8.dp),
            ) {
                Text(
                    text = data.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}
