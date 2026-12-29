/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/continue_card.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.poster_source.CustomPosterPrefs
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Poster-derived colours used across [ContinueCard]'s scrim, pill, and subtitle. */
data class ContinueCardColors(
    val scrimColor: Color,
    val pillBackground: Color,
    val pillForeground: Color,
    val subtitleColor: Color,
)

private fun rgbToHsl(color: Color): FloatArray {
    val argb = color.toArgb()
    val r = ((argb shr 16) and 255) / 255f
    val g = ((argb shr 8) and 255) / 255f
    val b = (argb and 255) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val l = (maxC + minC) / 2f
    if (maxC == minC) return floatArrayOf(0f, 0f, l)
    val d = maxC - minC
    val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
    var h = when (maxC) {
        r -> (g - b) / d + (if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    }
    h *= 60f
    return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun hslToColor(h: Float, s: Float, l: Float): Color {
    if (s == 0f) return Color(l, l, l, 1f)
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    val hk = ((h % 360f) + 360f) % 360f / 360f
    fun hue2rgb(tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    return Color(
        red = hue2rgb(hk + 1f / 3f),
        green = hue2rgb(hk),
        blue = hue2rgb(hk - 1f / 3f),
        alpha = 1f,
    )
}

fun continueCardColorsFor(dominant: Color?): ContinueCardColors {
    if (dominant == null) {
        return ContinueCardColors(
            scrimColor = AppColors.defaultBg,
            pillBackground = Color(0xFFE6E8F0),
            pillForeground = Color(0xFF101116),
            subtitleColor = Color(0xC7FFFFFF),
        )
    }
    val hsl = rgbToHsl(dominant)
    if (hsl[1] < 0.06f) {
        return ContinueCardColors(
            scrimColor = AppColors.defaultBg,
            pillBackground = Color(0xFFE6E8F0),
            pillForeground = Color(0xFF101116),
            subtitleColor = Color(0xC7FFFFFF),
        )
    }
    val h = hsl[0]
    val s = hsl[1]
    val scrimAccent = hslToColor(h, s.coerceIn(0.25f, 0.75f), 0.18f)
    val scrimColor = lerp(AppColors.defaultBg, scrimAccent, 0.55f)
    val pillBg = hslToColor(h, s.coerceIn(0.45f, 0.80f), 0.84f)
    val pillFg = hslToColor(h, s.coerceIn(0.30f, 0.65f), 0.11f)
    val subtitleCol = hslToColor(h, s.coerceIn(0.35f, 0.78f), 0.76f)
    return ContinueCardColors(
        scrimColor = scrimColor,
        pillBackground = pillBg,
        pillForeground = pillFg,
        subtitleColor = subtitleCol,
    )
}

fun formatContinueRemaining(
    l10n: AppStrings,
    positionMs: Long?,
    durationMs: Long?,
): String? {
    if (durationMs == null || durationMs <= 0L) return null
    val pos = (positionMs ?: 0L).coerceIn(0L, durationMs)
    val remaining = durationMs - pos
    if (remaining <= 0L) return null
    val totalMinutes = ((remaining / 60_000L).toInt()).coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    if (hours > 0 && minutes > 0) return l10n.remainingHoursMinutesLeft(hours, minutes)
    if (hours > 0) return l10n.remainingHoursLeft(hours)
    return l10n.remainingMinutesLeft(totalMinutes)
}

private fun formatEpisodeNumber(episodeNumber: Double): String =
    if (episodeNumber == episodeNumber.roundToInt().toDouble()) {
        episodeNumber.toInt().toString()
    } else {
        episodeNumber.toString()
    }

fun formatContinueSubtitle(
    l10n: AppStrings,
    subtitle: String? = null,
    seasonNumber: Int? = null,
    episodeNumber: Double? = null,
    episodeTitle: String? = null,
): String? {
    val custom = subtitle?.trim()
    if (!custom.isNullOrEmpty()) return custom
    val epTitle = episodeTitle?.trim()
    val hasEpTitle = !epTitle.isNullOrEmpty()
    if (seasonNumber != null && episodeNumber != null) {
        val se = l10n.continueSeasonEpisode(seasonNumber, formatEpisodeNumber(episodeNumber))
        val tail = if (hasEpTitle) epTitle!! else l10n.episodeLabel(episodeNumber.toInt())
        return "$se · $tail"
    }
    if (episodeNumber != null) {
        if (hasEpTitle) {
            return "${l10n.nextUpEpisodePrefix(formatEpisodeNumber(episodeNumber))} · $epTitle"
        }
        return l10n.episodeLabel(episodeNumber.toInt())
    }
    return if (hasEpTitle) epTitle else null
}

object ContinueCardSizing {
    const val BADGE_FONT_SIZE = 10f
    const val TITLE_FONT_SIZE = 14.5f
    const val SUBTITLE_FONT_SIZE = 11.5f

    fun minimumHeightDp(fontScale: Float): Float =
        ceil(36f + BADGE_FONT_SIZE * fontScale * 1.1f + (TITLE_FONT_SIZE + SUBTITLE_FONT_SIZE) * fontScale * 1.15f)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueCard(
    title: String,
    progress: Float,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    fallbackImageUrl: String? = null,
    headers: Map<String, String>? = null,
    positionMs: Long? = null,
    durationMs: Long? = null,
    subtitle: String? = null,
    seasonNumber: Int? = null,
    episodeNumber: Double? = null,
    episodeTitle: String? = null,
    cellWidth: Dp = 140.dp,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val l10n = appStrings()
    val posterRev by CustomPosterPrefs.revision.collectAsState()
    var customFailed by remember(imageUrl, fallbackImageUrl, posterRev) { mutableStateOf(false) }

    val usingCustom = !customFailed && fallbackImageUrl != null && fallbackImageUrl != imageUrl
    val resolvedUrl = if (usingCustom) imageUrl else (fallbackImageUrl ?: imageUrl)
    val effectiveHeaders = if (usingCustom) null else headers

    var dominantColor by remember(resolvedUrl) {
        mutableStateOf(resolvedUrl?.let { PosterPaletteCache.lookup(it) })
    }
    LaunchedEffect(resolvedUrl) {
        val url = resolvedUrl ?: return@LaunchedEffect
        if (url.isNotEmpty() && dominantColor == null) {
            dominantColor = PosterPaletteCache.load(context, url, effectiveHeaders)
        }
    }

    val colors = continueCardColorsFor(dominantColor)
    val remainingLabel = formatContinueRemaining(l10n, positionMs, durationMs)
    val subtitleText = formatContinueSubtitle(
        l10n = l10n,
        subtitle = subtitle,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeTitle,
    )
    val clampedProgress = progress.coerceIn(0f, 1f)

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "continue_card_scale",
    )

    Box(
        modifier = modifier
            .width(cellWidth)
            .aspectRatio(16f / 9f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.surface2)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { onTap?.invoke() },
                onLongClick = onLongPress,
            )
            .testTag("continue_card"),
    ) {
        if (!resolvedUrl.isNullOrEmpty()) {
            SizedCachedImage(
                imageUrl = resolvedUrl,
                contentDescription = title,
                headers = effectiveHeaders,
                contentScale = ContentScale.Crop,
                fadeInDurationMs = 180,
                placeholder = { Box(Modifier.fillMaxSize().background(AppColors.surface2)) },
                error = {
                    if (usingCustom) {
                        customFailed = true
                    }
                    Box(Modifier.fillMaxSize().background(AppColors.surface2))
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Top-left remaining time pill
        if (!remainingLabel.isNullOrEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.pillBackground)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("continue_remaining_pill"),
            ) {
                Text(
                    text = remainingLabel,
                    color = colors.pillForeground,
                    fontSize = ContinueCardSizing.BADGE_FONT_SIZE.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Poster-tinted bottom scrim
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to colors.scrimColor.copy(alpha = 0.78f),
                        1f to colors.scrimColor,
                    ),
                ),
        )

        // Extra-bold title + pastel subtitle above progress bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 13.dp),
        ) {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.body.copy(
                    color = Color.White,
                    fontSize = ContinueCardSizing.TITLE_FONT_SIZE.sp,
                    lineHeight = (ContinueCardSizing.TITLE_FONT_SIZE * 1.15f).sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.15).sp,
                ),
            )
            if (!subtitleText.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(1.5.dp))
                Text(
                    text = subtitleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.caption.copy(
                        color = colors.subtitleColor,
                        fontSize = ContinueCardSizing.SUBTITLE_FONT_SIZE.sp,
                        lineHeight = (ContinueCardSizing.SUBTITLE_FONT_SIZE * 1.15f).sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }

        // Inset floating rounded progress bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 4.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.22f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clampedProgress)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(AppColors.accent),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueReadingCard(
    title: String,
    progress: Float,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    headers: Map<String, String>? = null,
    subtitle: String? = null,
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val p = progress.coerceIn(0f, 1f)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "continue_reading_scale",
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.surface2)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { onTap?.invoke() },
                onLongClick = onLongPress,
            )
            .padding(8.dp)
            .testTag("continue_reading_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 60.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(AppColors.surface),
        ) {
            if (!imageUrl.isNullOrEmpty()) {
                SizedCachedImage(
                    imageUrl = imageUrl,
                    contentDescription = title,
                    headers = headers,
                    width = 46.dp,
                    height = 60.dp,
                    contentScale = ContentScale.Crop,
                    fadeInDurationMs = 180,
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = AppText.body.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    lineHeight = (13f * 1.12f).sp,
                ),
            )
            if (!subtitle.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.caption.copy(
                        color = AppColors.textSecondary,
                        fontSize = 11.5.sp,
                    ),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { p },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = AppColors.accent,
                trackColor = AppColors.hairline,
            )
        }
    }
}
