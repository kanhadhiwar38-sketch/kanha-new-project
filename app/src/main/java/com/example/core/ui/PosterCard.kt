/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/poster_card.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.metadata.TitleLogoService
import com.example.core.models.MediaItem
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.PosterBadgeStyle
import com.example.core.playback.PosterCardLayout
import com.example.core.playback.PosterCardSize
import com.example.core.playback.PosterTitlePlacement
import com.example.core.playback.PosterTitleStyle
import com.example.core.poster_source.CustomPosterPrefs
import com.example.core.poster_source.CustomPosterSource
import com.example.core.poster_source.CustomPosterSurface
import com.example.core.stremio.stremioPosterAspect
import com.example.core.stremio.stremioPosterImage
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvPosterTileHooks
import okhttp3.Headers
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val K_TITLE_GAP_DP = 8f

private fun posterPrefsOrNull(): PlaybackPrefs? = sl.getOrNull<PlaybackPrefs>()

@Composable
fun posterLayout(): PosterCardLayout {
    val rev by PlaybackPrefs.posterRevision.collectAsState()
    return remember(rev) { posterPrefsOrNull()?.posterCardLayout ?: PosterCardLayout.PORTRAIT }
}

private fun posterSizeFor(layout: PosterCardLayout): PosterCardSize {
    val prefs = posterPrefsOrNull()
    return if (layout == PosterCardLayout.WIDE) {
        prefs?.posterLandscapeSize ?: PosterCardSize.STANDARD
    } else {
        prefs?.posterPortraitSize ?: PosterCardSize.STANDARD
    }
}

@Composable
fun posterCardScale(): Float = when (posterSizeFor(posterLayout())) {
    PosterCardSize.SMALL -> 0.85f
    PosterCardSize.STANDARD -> 1.0f
    PosterCardSize.LARGE -> 1.15f
}

private fun columnsForSize(base: Int, size: PosterCardSize): Int = when (size) {
    PosterCardSize.SMALL -> base + 1
    PosterCardSize.STANDARD -> base
    PosterCardSize.LARGE -> base - 1
}

private fun responsiveColumns(
    desired: Int,
    availableWidth: Float,
    minimumCellWidth: Float,
    spacing: Float,
    maxColumns: Int,
    minColumns: Int = 1,
): Int {
    val widthLimit = floor((availableWidth + spacing) / (minimumCellWidth + spacing))
        .toInt()
        .coerceIn(1, maxColumns)
    val floorCols = min(minColumns, widthLimit)
    return desired.coerceIn(floorCols, widthLimit)
}

@Composable
fun posterGridColumns(tabletFit: Boolean = true): Int {
    val wide = posterLayout() == PosterCardLayout.WIDE
    val config = LocalConfiguration.current
    val availableWidth = (config.screenWidthDp - 32).toFloat().coerceAtLeast(120f)
    val base = if (wide) 2 else 3
    val size = posterSizeFor(if (wide) PosterCardLayout.WIDE else PosterCardLayout.PORTRAIT)
    if (tabletFit && isTabletLayout()) {
        val fit = floor((availableWidth + 12f) / ((if (wide) 200f else 128f) + 12f)).toInt()
        return columnsForSize(max(fit, base), size).coerceIn(2, 9)
    }
    return responsiveColumns(
        desired = columnsForSize(base, size),
        availableWidth = availableWidth,
        minimumCellWidth = if (wide) 110f else 72f,
        spacing = 12f,
        maxColumns = if (wide) 2 else 6,
        minColumns = if (wide) 2 else 1,
    )
}

@Composable
fun posterGridCellWidth(): Dp {
    val columns = posterGridColumns()
    val widthDp = LocalConfiguration.current.screenWidthDp.toFloat()
    return ((widthDp - 32f - 12f * (columns - 1)) / columns).coerceAtLeast(64f).dp
}

@Composable
fun posterRowWidth(): Dp {
    val wide = posterLayout() == PosterCardLayout.WIDE
    return ((if (wide) 184f else 116f) * posterCardScale()).dp
}

@Composable
fun posterRowHeight(): Dp {
    val wide = posterLayout() == PosterCardLayout.WIDE
    val width = posterRowWidth()
    val inside = posterTitleInside(wide = wide)
    val fontScale = LocalDensity.current.fontScale
    return posterCellHeight(
        cellWidth = width.value,
        fontScale = fontScale,
        wide = wide,
        titleInside = inside,
    ).dp
}

@Composable
fun tvPosterGridColumns(): Int {
    val wide = posterLayout() == PosterCardLayout.WIDE
    val availableWidth = (LocalConfiguration.current.screenWidthDp - 80).toFloat().coerceAtLeast(240f)
    val size = posterSizeFor(if (wide) PosterCardLayout.WIDE else PosterCardLayout.PORTRAIT)
    return responsiveColumns(
        desired = columnsForSize(if (wide) 4 else 6, size),
        availableWidth = availableWidth,
        minimumCellWidth = if (wide) 150f else 100f,
        spacing = 18f,
        maxColumns = 10,
    )
}

@Composable
fun tvPosterGridAspect(): Float {
    val wide = posterLayout() == PosterCardLayout.WIDE
    val placement = posterPrefsOrNull()?.posterTitlePlacement ?: PosterTitlePlacement.ADAPTIVE
    if (placement == PosterTitlePlacement.ADAPTIVE) {
        return if (wide) 16f / 9f else 0.56f
    }
    val columns = tvPosterGridColumns()
    val screenW = LocalConfiguration.current.screenWidthDp.toFloat()
    val width = (screenW - 80f - 18f * (columns - 1)) / columns
    val artHeight = if (wide) width * 9f / 16f else width * 1.5f
    val titleHeight = if (posterTitleInside(wide = wide)) 0f else K_TITLE_GAP_DP + 20f
    return width / (artHeight + titleHeight)
}

fun posterTitleInside(wide: Boolean, item: MediaItem? = null): Boolean {
    val placement = posterPrefsOrNull()?.posterTitlePlacement ?: PosterTitlePlacement.ADAPTIVE
    return when (placement) {
        PosterTitlePlacement.ADAPTIVE -> {
            if (item != null && item.sourceId == "stremio") {
                val aspect = stremioPosterAspect(
                    item,
                    landscape = (posterPrefsOrNull()?.posterCardLayout ?: PosterCardLayout.PORTRAIT) == PosterCardLayout.WIDE,
                )
                if (aspect != null) aspect > 1f else wide
            } else {
                wide
            }
        }
        PosterTitlePlacement.INSIDE -> true
        PosterTitlePlacement.BELOW -> false
    }
}

private fun stremioUsesLandscapeBanner(item: MediaItem, landscape: Boolean): Boolean =
    landscape && !item.banner.isNullOrBlank() && item.landscapePoster.isNullOrBlank()

fun posterTitleBoxHeight(fontScale: Float = 1f): Float {
    val captionSize = AppText.caption.fontSize.value
    val captionLineHeight = if (AppText.caption.lineHeight.isSp) {
        AppText.caption.lineHeight.value
    } else {
        captionSize * 1.3f
    }
    return ceil(captionLineHeight * fontScale) * 2f
}

fun posterCellHeight(
    cellWidth: Float,
    fontScale: Float = 1f,
    wide: Boolean = false,
    titleInside: Boolean = false,
    artAspectRatio: Float? = null,
): Float {
    val artHeight = when {
        artAspectRatio != null && artAspectRatio > 0f -> cellWidth / artAspectRatio
        wide -> cellWidth * 9f / 16f
        else -> cellWidth * 1.5f
    }
    val titleHeight = if (titleInside) 0f else K_TITLE_GAP_DP + posterTitleBoxHeight(fontScale)
    val height = artHeight + titleHeight
    return if (titleHeight == 0f) height else ceil(height)
}

fun posterCellAspect(
    cellWidth: Float,
    fontScale: Float = 1f,
    wide: Boolean = false,
    titleInside: Boolean = false,
): Float = cellWidth / posterCellHeight(cellWidth, fontScale, wide, titleInside)

@Composable
fun posterGridAspect(): Float {
    val wide = posterLayout() == PosterCardLayout.WIDE
    val cellW = posterGridCellWidth().value
    val fontScale = LocalDensity.current.fontScale
    return posterCellAspect(
        cellWidth = cellW,
        fontScale = fontScale,
        wide = wide,
        titleInside = posterTitleInside(wide = wide),
    )
}

/**
 * Shared poster card used across shelves, grids, relations, and TV tiles.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun PosterCard(
    title: String,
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
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    wideOverride: Boolean? = null,
    cellWidth: Dp = 116.dp,
    surface: CustomPosterSurface? = null,
    showTitle: Boolean = true,
    logoItem: MediaItem? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val posterRev by PlaybackPrefs.posterRevision.collectAsState()
    val customRev by CustomPosterPrefs.revision.collectAsState()

    val prefs = remember(posterRev) { posterPrefsOrNull() }
    val landscapeMode = (prefs?.posterCardLayout ?: PosterCardLayout.PORTRAIT) == PosterCardLayout.WIDE
    val wide = wideOverride ?: landscapeMode
    val titleInside = remember(posterRev, wide, wideOverride, logoItem) {
        posterTitleInside(wide = wide, item = if (wideOverride == null) null else logoItem)
    }

    val stremio = logoItem?.sourceId == "stremio"
    val originalArtUrl = remember(stremio, logoItem, landscapeMode, wideOverride, wide, wideImageUrl, imageUrl) {
        when {
            stremio && logoItem != null -> stremioPosterImage(logoItem, landscape = landscapeMode)
            wideOverride == null && wide && !wideImageUrl.isNullOrEmpty() -> wideImageUrl
            else -> imageUrl
        }
    }

    var customArtFailed by remember(originalArtUrl, customRev) { mutableStateOf(false) }
    val customArtUrl = remember(customArtFailed, surface, logoItem, wide, customRev) {
        if (customArtFailed || surface == null || logoItem == null) {
            null
        } else {
            CustomPosterSource.urlForItem(
                item = logoItem,
                surface = surface,
                shape = if (wide) "landscape" else "poster",
            )
        }
    }
    val usingCustomArt = customArtUrl != null
    val hideLabels = usingCustomArt && CustomPosterPrefs.hideLabelsOnCustom
    val artUrl = customArtUrl ?: originalArtUrl

    val addonOverlay = stremio &&
        logoItem != null &&
        (prefs?.posterTitlePlacement ?: PosterTitlePlacement.ADAPTIVE) == PosterTitlePlacement.ADAPTIVE &&
        stremioUsesLandscapeBanner(logoItem, landscape = landscapeMode) &&
        artUrl == logoItem.banner
    val overlayTitle = !hideLabels && (titleInside || addonOverlay)

    val hasBottomBadges = !hideLabels &&
        (tags.isNotEmpty() || (prefs?.posterProgressBadge == true && !progressBadge.isNullOrEmpty()))
    val showGenre = !hideLabels && wide && prefs?.posterGenreBadge == true && genres.isNotEmpty()
    val showAdult = !hideLabels && prefs?.posterAdultBadge == true && isAdult
    val hasRightBadges = showGenre || showAdult
    val showQuality = !qualityBadge.isNullOrEmpty() && (prefs?.posterQualityBadge ?: true)
    val showScore = scoreBadge != null && qualityBadge.isNullOrEmpty() && (prefs?.posterScoreBadge ?: true)
    val showCount = !topLeftBadge.isNullOrEmpty() && (prefs?.posterBehindBadge ?: true)
    val showDub = !dubBadge.isNullOrEmpty() && (prefs?.posterAudioBadge ?: true)
    val hasTopRight = !hideLabels && (showQuality || showScore || topRightBadge != null)
    val hasTopLeft = !hideLabels && (showCount || showDub)
    val hasBottomScrim = overlayTitle || hasBottomBadges || hasRightBadges
    val tinted = prefs?.posterBadgeStyle != PosterBadgeStyle.CLASSIC
    val needsPalette = tinted && (hasTopRight || hasTopLeft || hasBottomScrim) && !artUrl.isNullOrEmpty()

    var extractedColor by remember(artUrl, needsPalette) {
        mutableStateOf(if (needsPalette && artUrl != null) PosterPaletteCache.lookup(artUrl) else null)
    }

    LaunchedEffect(artUrl, needsPalette, usingCustomArt) {
        if (needsPalette && artUrl != null && extractedColor == null) {
            val effHeaders = if (!usingCustomArt && artUrl == imageUrl) headers else null
            extractedColor = PosterPaletteCache.load(context, artUrl, effHeaders)
        }
    }

    val colors = remember(tinted, extractedColor) {
        if (tinted) continueCardColorsFor(extractedColor) else null
    }
    val tight = cellWidth < 120.dp
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val interactive = onTap != null || onLongPress != null
    val scale by animateFloatAsState(
        targetValue = if (interactive && pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "poster_press_scale",
    )

    val artAspect = remember(wide, logoItem, landscapeMode) {
        logoItem?.let { stremioPosterAspect(it, landscape = landscapeMode) }
            ?: if (wide) 16f / 9f else 2f / 3f
    }
    val artHeightDp = (cellWidth.value / artAspect).dp
    val titleBoxHeightDp = posterTitleBoxHeight(density.fontScale).dp

    val clickableMod = if (interactive) {
        Modifier
            .testTag("poster_card")
            .semantics { contentDescription = title }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = { onTap?.invoke() },
                onLongClick = onLongPress,
            )
    } else {
        Modifier.testTag("poster_card")
    }

    Column(
        modifier = modifier
            .width(cellWidth)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(clickableMod),
        horizontalAlignment = Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(artHeightDp)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.surface2),
        ) {
            if (!artUrl.isNullOrEmpty()) {
                var failedSet by remember(artUrl) { mutableStateOf(emptySet<String>()) }
                val activeUrl = remember(artUrl, failedSet, customArtFailed, stremio, logoItem, landscapeMode, originalArtUrl) {
                    if (artUrl !in failedSet) {
                        artUrl
                    } else if (!originalArtUrl.isNullOrEmpty() && originalArtUrl !in failedSet) {
                        originalArtUrl
                    } else if (stremio && !usingCustomArt && logoItem != null) {
                        stremioPosterImage(logoItem, landscape = landscapeMode, failedUrls = failedSet)
                    } else {
                        null
                    }
                }
                if (activeUrl != null) {
                    val effHeaders = if (activeUrl == imageUrl) headers else null
                    val decodeW = with(density) { cellWidth.roundToPx().coerceAtLeast(1) }
                    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
                    val model = nativeCoverModel(activeUrl, effHeaders)
                    val request = remember(activeUrl, effHeaders, decodeW, isTv) {
                        ImageRequest.Builder(context)
                            .data(model)
                            .size(decodeW)
                            .crossfade(!isTv)
                            .apply {
                                if (model is String && !effHeaders.isNullOrEmpty()) {
                                    val hb = Headers.Builder()
                                    effHeaders.forEach { (k, v) ->
                                        if (k != "x-ani-src" && k != "x-mihon-src") hb.add(k, v)
                                    }
                                    headers(hb.build())
                                }
                            }
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        onState = { state ->
                            if (state is AsyncImagePainter.State.Error) {
                                if (usingCustomArt && activeUrl == customArtUrl) {
                                    customArtFailed = true
                                }
                                failedSet = failedSet + activeUrl
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            if (colors != null && (hasTopLeft || hasTopRight)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(tintedPosterScrim(colors.scrimColor, top = true)),
                )
            }
            if (colors != null && hasBottomScrim) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(tintedPosterScrim(colors.scrimColor, top = false)),
                )
            } else if (hasBottomScrim) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AppColors.scrim),
                )
            }

            if (hasTopRight) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showQuality && qualityBadge != null) {
                        PosterTag(text = qualityBadge, colors = colors, tight = tight)
                    } else if (showScore && scoreBadge != null) {
                        ScoreTag(score = scoreBadge, colors = colors, tight = tight)
                    }
                    if (topRightBadge != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        topRightBadge()
                    }
                }
            }

            if (hasTopLeft) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showCount && topLeftBadge != null) {
                        CountChip(text = topLeftBadge, colors = colors, tight = tight)
                    }
                    if (showDub && dubBadge != null) {
                        if (showCount) Spacer(modifier = Modifier.width(4.dp))
                        PosterTag(text = dubBadge, colors = colors, tight = tight)
                    }
                }
            }

            if (hasBottomScrim) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    if (overlayTitle || hasBottomBadges) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            if (hasBottomBadges) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    for (label in tags) {
                                        PosterTag(
                                            text = label,
                                            maxWidth = (cellWidth - 22.dp).coerceAtLeast(36.dp),
                                            colors = colors,
                                            tight = tight,
                                        )
                                    }
                                    if (prefs?.posterProgressBadge == true && !progressBadge.isNullOrEmpty()) {
                                        PosterTag(
                                            text = progressBadge,
                                            maxWidth = (cellWidth - 22.dp).coerceAtLeast(36.dp),
                                            colors = colors,
                                            tight = tight,
                                        )
                                    }
                                }
                                if (overlayTitle && title.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            }
                            if (overlayTitle && title.isNotEmpty()) {
                                val titleMod = if (!showTitle) Modifier.clearAndSetSemantics { } else Modifier
                                Box(modifier = titleMod) {
                                    PosterCardTitle(
                                        title = title,
                                        logoItem = logoItem,
                                        width = (cellWidth - 12.dp).coerceAtLeast(48.dp),
                                        maxHeight = if (wide) 34.dp else 54.dp,
                                        inside = true,
                                        addonOverlay = addonOverlay,
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    if (hasRightBadges) {
                        if (overlayTitle || hasBottomBadges) Spacer(modifier = Modifier.width(4.dp))
                        if (showGenre) {
                            PosterTag(
                                text = genres.first(),
                                maxWidth = cellWidth * 0.3f,
                                colors = colors,
                                tight = tight,
                            )
                        }
                        if (showGenre && showAdult) Spacer(modifier = Modifier.width(3.dp))
                        if (showAdult) {
                            PosterTag(text = "18+", colors = colors, tight = tight)
                        }
                    }
                }
            }
        }

        if (showTitle && !titleInside) {
            Spacer(modifier = Modifier.height(K_TITLE_GAP_DP.dp))
            Box(modifier = Modifier.height(titleBoxHeightDp)) {
                PosterCardTitle(
                    title = title,
                    logoItem = logoItem,
                    width = cellWidth,
                    maxHeight = titleBoxHeightDp,
                    inside = false,
                )
            }
        }
    }
}

@Composable
fun PosterCardTitle(
    title: String,
    width: Dp,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    logoItem: MediaItem? = null,
    inside: Boolean = true,
    maxLines: Int = 2,
    textStyle: TextStyle? = null,
    addonOverlay: Boolean = false,
) {
    val posterRev by PlaybackPrefs.posterRevision.collectAsState()
    val prefs = remember(posterRev) { posterPrefsOrNull() }
    var logoUrl by remember(
        title,
        logoItem?.id,
        logoItem?.tmdbId,
        logoItem?.englishTitle,
        logoItem?.titleLogo,
        posterRev,
    ) { mutableStateOf<String?>(null) }

    LaunchedEffect(
        title,
        logoItem?.id,
        logoItem?.tmdbId,
        logoItem?.englishTitle,
        logoItem?.titleLogo,
        posterRev,
    ) {
        if (prefs?.posterTitleStyle != PosterTitleStyle.ARTWORK || logoItem == null) {
            logoUrl = null
            return@LaunchedEffect
        }
        val service = sl.getOrNull<TitleLogoService>() ?: return@LaunchedEffect
        logoUrl = runCatching { service.logoForPoster(logoItem) }.getOrNull()
    }

    val addonLogo = if (addonOverlay) logoItem?.titleLogo?.trim() else null
    val validAddonLogo = addonLogo?.takeIf {
        it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
    }
    val resolvedLogo = validAddonLogo
        ?: if (prefs?.posterTitleStyle == PosterTitleStyle.ARTWORK) logoUrl else null

    var logoFailed by remember(resolvedLogo) { mutableStateOf(false) }

    if (resolvedLogo != null && !logoFailed) {
        AsyncImage(
            model = resolvedLogo,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            onState = { state ->
                if (state is AsyncImagePainter.State.Error) {
                    logoFailed = true
                }
            },
            modifier = modifier.size(width = width, height = maxHeight),
        )
    } else {
        Text(
            text = title,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            style = textStyle ?: AppText.caption.copy(
                color = AppColors.textPrimary,
                fontWeight = if (inside) FontWeight.Bold else AppText.caption.fontWeight,
            ),
            modifier = modifier,
        )
    }
}

private fun tintedPosterScrim(color: Color, top: Boolean): Brush = if (top) {
    Brush.verticalGradient(
        0.0f to color.copy(alpha = 0.52f),
        0.12f to color.copy(alpha = 0.18f),
        0.32f to Color.Transparent,
    )
} else {
    Brush.verticalGradient(
        0.52f to Color.Transparent,
        0.78f to color.copy(alpha = 0.62f),
        1.0f to color.copy(alpha = 0.96f),
    )
}

@Composable
private fun TintedPosterPill(
    text: String,
    colors: ContinueCardColors,
    tight: Boolean,
    maxWidth: Dp? = null,
    showStar: Boolean = false,
    fontSizeSp: Float = 9f,
) {
    val textMod = if (maxWidth != null) Modifier.widthIn(max = maxWidth) else Modifier
    Row(
        modifier = Modifier
            .background(colors.pillBackground, CircleShape)
            .padding(
                horizontal = if (tight) 7.dp else 8.dp,
                vertical = if (tight) 3.dp else 3.5.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showStar) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = colors.pillForeground,
                modifier = Modifier.size(10.dp),
            )
            Spacer(modifier = Modifier.width(2.dp))
        }
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = AppText.caption.copy(
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.1f).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.1.sp,
                color = colors.pillForeground,
            ),
            modifier = textMod,
        )
    }
}

@Composable
private fun ScoreTag(
    score: Int,
    colors: ContinueCardColors?,
    tight: Boolean,
) {
    val outOfTen = String.format(java.util.Locale.US, "%.1f", score / 10.0)
    if (colors != null) {
        TintedPosterPill(text = outOfTen, colors = colors, tight = tight, showStar = true)
        return
    }
    Row(
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(start = 4.dp, top = 2.dp, end = 5.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = Color(0xFFFFC53D),
            modifier = Modifier.size(10.dp),
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = outOfTen,
            style = AppText.caption.copy(
                fontSize = 9.sp,
                lineHeight = (9f * 1.1f).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp,
                color = Color.White,
            ),
        )
    }
}

@Composable
private fun CountChip(
    text: String,
    colors: ContinueCardColors?,
    tight: Boolean,
) {
    if (colors != null) {
        TintedPosterPill(text = text, colors = colors, tight = tight, fontSizeSp = 11f)
        return
    }
    Box(
        modifier = Modifier
            .shadow(4.dp, CircleShape)
            .background(AppColors.accent, CircleShape)
            .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            style = AppText.caption.copy(
                fontSize = 11.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.2.sp,
                color = Color.White,
            ),
        )
    }
}

@Composable
private fun PosterTag(
    text: String,
    colors: ContinueCardColors?,
    tight: Boolean,
    maxWidth: Dp? = null,
) {
    if (colors != null) {
        TintedPosterPill(text = text, colors = colors, tight = tight, maxWidth = maxWidth)
        return
    }
    val textMod = if (maxWidth != null) Modifier.widthIn(max = maxWidth) else Modifier
    Box(
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = AppText.caption.copy(
                fontSize = 9.sp,
                lineHeight = (9f * 1.1f).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = Color.White,
            ),
            modifier = textMod,
        )
    }
}

/**
 * Registers shared [PosterCard] and [PosterCardTitle] into [TvPosterTileHooks]
 * so TV tiles reuse identical poster styling, custom poster sources, and
 * palette-tinted badges.
 */
fun bindTvPosterTileHooks() {
    TvPosterTileHooks.posterTitleInsideResolver = { wide, item ->
        posterTitleInside(wide = wide, item = item)
    }
    TvPosterTileHooks.renderPosterCard = { data, maxWidth, wide ->
        PosterCard(
            title = data.title,
            imageUrl = data.imageUrl,
            wideImageUrl = data.wideImageUrl,
            headers = data.headers,
            tags = data.tags,
            qualityBadge = data.qualityBadge,
            dubBadge = data.dubBadge,
            topLeftBadge = data.topLeftBadge,
            scoreBadge = data.scoreBadge,
            genres = data.genres,
            isAdult = data.isAdult,
            progressBadge = data.progressBadge,
            topRightBadge = data.topRightBadge,
            wideOverride = wide,
            cellWidth = maxWidth,
            surface = data.surface,
            showTitle = false,
            logoItem = data.logoItem,
            onTap = null,
        )
    }
    TvPosterTileHooks.renderPosterTitle = { title, logoItem, maxWidth ->
        PosterCardTitle(
            title = title,
            logoItem = logoItem,
            width = maxWidth,
            maxHeight = 20.dp,
            inside = false,
            maxLines = 1,
            textStyle = AppText.caption.copy(
                color = AppColors.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}
