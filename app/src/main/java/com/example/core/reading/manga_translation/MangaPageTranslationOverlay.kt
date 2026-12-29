/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/manga_translation/manga_page_translation_overlay.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading.manga_translation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Maps normalized image bounds `[0..1]` into the visible portion of [outputRect]
 * following Compose [contentScale] and [alignment].
 */
fun mapMangaNormalizedBounds(
    normalizedBounds: Rect,
    imageSize: Size,
    outputRect: Rect,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
): Rect? {
    if (!isValidNormalizedBounds(normalizedBounds) ||
        !imageSize.width.isFinite() ||
        !imageSize.height.isFinite() ||
        imageSize.width <= 0f ||
        imageSize.height <= 0f ||
        !outputRect.left.isFinite() ||
        !outputRect.top.isFinite() ||
        !outputRect.right.isFinite() ||
        !outputRect.bottom.isFinite() ||
        outputRect.isEmpty
    ) {
        return null
    }

    val scaleFactor = contentScale.computeScaleFactor(imageSize, outputRect.size)
    if (!scaleFactor.scaleX.isFinite() ||
        !scaleFactor.scaleY.isFinite() ||
        scaleFactor.scaleX <= 0f ||
        scaleFactor.scaleY <= 0f
    ) {
        return null
    }

    val scaledW = imageSize.width * scaleFactor.scaleX
    val scaledH = imageSize.height * scaleFactor.scaleY
    val alignedOffset = alignment.align(
        size = androidx.compose.ui.unit.IntSize(scaledW.roundToInt(), scaledH.roundToInt()),
        space = androidx.compose.ui.unit.IntSize(
            outputRect.width.roundToInt(),
            outputRect.height.roundToInt(),
        ),
        layoutDirection = androidx.compose.ui.unit.LayoutDirection.Ltr,
    )

    val destLeft = outputRect.left + alignedOffset.x
    val destTop = outputRect.top + alignedOffset.y
    val destinationRect = Rect(destLeft, destTop, destLeft + scaledW, destTop + scaledH)

    val mapped = Rect(
        left = destinationRect.left + normalizedBounds.left * destinationRect.width,
        top = destinationRect.top + normalizedBounds.top * destinationRect.height,
        right = destinationRect.left + normalizedBounds.right * destinationRect.width,
        bottom = destinationRect.top + normalizedBounds.bottom * destinationRect.height,
    )
    val clipped = mapped.intersect(destinationRect).intersect(outputRect)
    return if (clipped.isEmpty) null else clipped
}

private data class BubbleLayout(
    val region: MangaTranslatedRegion,
    val sourceIndex: Int,
    val sourceBounds: Rect,
    val preferredTextWidthPx: Float,
    var fontScale: Float = 1f,
    var bubbleBounds: Rect = sourceBounds,
)

private fun lineWidthCandidates(
    preferredWidth: Float,
    sourceWidth: Float,
): List<Float> {
    val minimumWidth = min(preferredWidth, max(1f, sourceWidth - 2f))
    return linkedSetOf(
        preferredWidth,
        max(minimumWidth, preferredWidth * 0.8f),
        max(minimumWidth, preferredWidth * 0.6f),
        minimumWidth,
    ).sortedByDescending { it }
}

private fun bubblePositionCandidates(
    anchor: Rect,
    width: Float,
    height: Float,
    pageBounds: Rect,
): List<Rect> {
    val maxLeft = max(pageBounds.left, pageBounds.right - width)
    val maxTop = max(pageBounds.top, pageBounds.bottom - height)
    val lefts = linkedSetOf(
        anchor.center.x - width / 2f,
        anchor.left,
        anchor.right - width,
    )
    val tops = linkedSetOf(
        anchor.center.y - height / 2f,
        anchor.top,
        anchor.bottom - height,
    )
    val candidates = LinkedHashSet<Rect>()
    for (cl in lefts) {
        val left = cl.coerceIn(pageBounds.left, maxLeft)
        for (ct in tops) {
            val top = ct.coerceIn(pageBounds.top, maxTop)
            candidates.add(Rect(left, top, left + width, top + height))
        }
    }
    return candidates.sortedBy { c ->
        val dx = c.center.x - anchor.center.x
        val dy = c.center.y - anchor.center.y
        dx * dx + dy * dy
    }
}

private fun Rect.overlapsInflated(other: Rect, delta: Float): Boolean {
    val ol = other.left - delta
    val ot = other.top - delta
    val or = other.right + delta
    val ob = other.bottom + delta
    return left < or && right > ol && top < ob && bottom > ot
}

private fun bubbleIsClear(
    candidate: Rect,
    sourceIndex: Int,
    sourceBounds: List<Rect>,
    placedBubbles: List<Rect>,
): Boolean {
    for (i in sourceBounds.indices) {
        if (i == sourceIndex) continue
        if (candidate.overlapsInflated(sourceBounds[i], 1f)) return false
    }
    for (placed in placedBubbles) {
        if (candidate.overlapsInflated(placed, 1f)) return false
    }
    return true
}

/**
 * Displays translated manga page text over its source image without consuming
 * pointer events so taps and zoom gestures still reach the page beneath it.
 */
@Composable
fun MangaPageTranslationOverlay(
    result: MangaPageTranslationResult,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    textStyle: TextStyle? = null,
    backgroundColor: Color = Color(0xFF000000),
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val fallbackStyle = MaterialTheme.typography.bodyMedium.copy(
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val resolvedStyle = textStyle ?: fallbackStyle

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        val outputWidthPx = with(density) { maxWidth.toPx() }
        val outputHeightPx = with(density) { maxHeight.toPx() }
        if (outputWidthPx > 0f && outputHeightPx > 0f) {
            val outputRect = Rect(Offset.Zero, Size(outputWidthPx, outputHeightPx))
            val imageSize = Size(result.imageWidth.toFloat(), result.imageHeight.toFloat())
            val padPx = with(density) { 2.dp.toPx() }

            val layouts = ArrayList<BubbleLayout>()
            for (region in result.regions) {
                if (region.translatedText.isBlank()) continue
                val bounds = mapMangaNormalizedBounds(
                    normalizedBounds = region.normalizedBounds,
                    imageSize = imageSize,
                    outputRect = outputRect,
                    contentScale = contentScale,
                    alignment = alignment,
                ) ?: continue

                val measured = textMeasurer.measure(
                    text = region.translatedText,
                    style = resolvedStyle.copy(textAlign = TextAlign.Center),
                    softWrap = true,
                )
                val maxLineWidth = min(outputRect.width, max(1f, outputRect.width * 0.42f))
                val preferredTextWidth = min(max(1f, measured.size.width.toFloat()), maxLineWidth)

                layouts.add(
                    BubbleLayout(
                        region = region,
                        sourceIndex = layouts.size,
                        sourceBounds = bounds,
                        preferredTextWidthPx = preferredTextWidth,
                    ),
                )
            }

            val sourceBounds = layouts.map { it.sourceBounds }
            val placedBubbles = ArrayList<Rect>(layouts.size)

            for (layout in layouts) {
                var placed = false
                for (textWidth in lineWidthCandidates(
                    preferredWidth = layout.preferredTextWidthPx,
                    sourceWidth = layout.sourceBounds.width,
                )) {
                    val wrapped = textMeasurer.measure(
                        text = layout.region.translatedText,
                        style = resolvedStyle.copy(textAlign = TextAlign.Center),
                        constraints = Constraints(maxWidth = max(1, textWidth.roundToInt())),
                        softWrap = true,
                    )
                    val bubbleW = min(
                        outputRect.width,
                        max(layout.sourceBounds.width, textWidth + padPx),
                    )
                    val bubbleH = min(
                        outputRect.height,
                        max(layout.sourceBounds.height, wrapped.size.height.toFloat() + padPx),
                    )
                    val candidates = bubblePositionCandidates(
                        anchor = layout.sourceBounds,
                        width = bubbleW,
                        height = bubbleH,
                        pageBounds = outputRect,
                    )
                    for (candidate in candidates) {
                        if (!bubbleIsClear(candidate, layout.sourceIndex, sourceBounds, placedBubbles)) {
                            continue
                        }
                        layout.bubbleBounds = candidate
                        placedBubbles.add(candidate)
                        placed = true
                        break
                    }
                    if (placed) break
                }
                if (!placed) {
                    layout.bubbleBounds = layout.sourceBounds
                    placedBubbles.add(layout.sourceBounds)
                }
            }

            for (layout in layouts) {
                val b = layout.bubbleBounds
                val widthDp = with(density) { b.width.toDp() }
                val heightDp = with(density) { b.height.toDp() }
                val text = layout.region.translatedText

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .offset { IntOffset(b.left.roundToInt(), b.top.roundToInt()) }
                        .size(width = widthDp, height = heightDp)
                        .background(backgroundColor, RoundedCornerShape(3.dp))
                        .padding(1.dp)
                        .semantics { contentDescription = text },
                ) {
                    Text(
                        text = text,
                        style = resolvedStyle,
                        textAlign = TextAlign.Center,
                        softWrap = true,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
