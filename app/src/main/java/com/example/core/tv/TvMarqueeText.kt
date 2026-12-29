/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_marquee_text.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/**
 * One line of text that scrolls sideways in a loop when it is too long to
 * fit, like a long song title on a music player; text that fits is drawn
 * as a plain [Text].
 *
 * Each loop pauses for [pauseMs] at the start, then slides the text left at
 * [speedDpPerSec] until the repeated copy (after [gap]) returns to origin.
 */
@Composable
fun TvMarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    gap: Dp = 32.dp,
    speedDpPerSec: Float = 40f,
    pauseMs: Long = 1200L,
) {
    val context = LocalContext.current
    val animationsDisabled = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (_: Throwable) {
            false
        }
    }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val textWidthPx = remember(text, style, density) {
            textMeasurer.measure(text = text, style = style, maxLines = 1).size.width.toFloat()
        }
        val gapPx = with(density) { gap.toPx() }
        val fits = !maxWidthPx.isFinite() || textWidthPx <= maxWidthPx

        if (fits || animationsDisabled) {
            Text(
                text = text,
                style = style,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        } else {
            val distancePx = textWidthPx + gapPx
            val distanceDp = with(density) { distancePx.toDp().value }
            val slideMs = ((distanceDp / speedDpPerSec) * 1000f).roundToInt().coerceAtLeast(300)
            val offsetPx = remember(text, distancePx) { Animatable(0f) }

            LaunchedEffect(text, distancePx, slideMs, pauseMs) {
                while (isActive) {
                    offsetPx.snapTo(0f)
                    delay(pauseMs)
                    offsetPx.animateTo(
                        targetValue = distancePx,
                        animationSpec = tween(durationMillis = slideMs, easing = LinearEasing),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .wrapContentWidth(align = Alignment.Start, unbounded = true)
                    .graphicsLayer { translationX = -offsetPx.value },
            ) {
                Text(
                    text = text,
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(modifier = Modifier.width(gap))
                Text(
                    text = text,
                    style = style,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
    }
}
