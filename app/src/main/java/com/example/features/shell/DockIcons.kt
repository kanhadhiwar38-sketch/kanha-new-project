/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/shell/dock_icons.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.ui.DockTab

enum class DockGlyph {
    HOME,
    BOOKMARK,
    CALENDAR,
    SEARCH,
    DOWNLOAD,
    BELL,
}

fun dockGlyphFor(tab: DockTab): DockGlyph? = when (tab) {
    DockTab.HOME -> DockGlyph.HOME
    DockTab.MY_LIST -> DockGlyph.BOOKMARK
    DockTab.SEARCH -> DockGlyph.SEARCH
    else -> null
}

@Composable
fun DockIcon(
    glyph: DockGlyph,
    color: Color,
    filled: Boolean = false,
    size: Dp = 23.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val factor = this.size.minDimension / 24f
        scale(scaleX = factor, scaleY = factor, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val thinStroke = Stroke(width = 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val binderStroke = Stroke(
                width = if (filled) 1.9f else 1.7f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )

            when (glyph) {
                DockGlyph.HOME -> {
                    val p = Path().apply {
                        moveTo(4.5f, 10.2f)
                        lineTo(12f, 4f)
                        lineTo(19.5f, 10.2f)
                        lineTo(19.5f, 19f)
                        arcTo(
                            rect = Rect(16.3f, 17.4f, 19.5f, 20.6f),
                            startAngleDegrees = 0f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                        lineTo(6.1f, 20.6f)
                        arcTo(
                            rect = Rect(4.5f, 17.4f, 7.7f, 20.6f),
                            startAngleDegrees = 90f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                        close()
                    }
                    drawPath(p, color = color, style = if (filled) Fill else stroke)
                    if (filled) drawPath(p, color = color, style = thinStroke)
                }

                DockGlyph.BOOKMARK -> {
                    val p = Path().apply {
                        moveTo(6.8f, 4.2f)
                        lineTo(17.2f, 4.2f)
                        lineTo(17.2f, 19.6f)
                        lineTo(12f, 16.3f)
                        lineTo(6.8f, 19.6f)
                        close()
                    }
                    drawPath(p, color = color, style = if (filled) Fill else stroke)
                    if (filled) drawPath(p, color = color, style = thinStroke)
                }

                DockGlyph.CALENDAR -> {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(4f, 5.6f),
                        size = Size(16f, 14.8f),
                        cornerRadius = CornerRadius(3.2f, 3.2f),
                        style = if (filled) Fill else stroke,
                    )
                    if (!filled) {
                        drawLine(
                            color = color,
                            start = Offset(4f, 10.4f),
                            end = Offset(20f, 10.4f),
                            strokeWidth = 1.5f,
                            cap = StrokeCap.Round,
                        )
                    }
                    drawLine(
                        color = color,
                        start = Offset(8.4f, 3.6f),
                        end = Offset(8.4f, 6.8f),
                        strokeWidth = binderStroke.width,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = color,
                        start = Offset(15.6f, 3.6f),
                        end = Offset(15.6f, 6.8f),
                        strokeWidth = binderStroke.width,
                        cap = StrokeCap.Round,
                    )
                }

                DockGlyph.SEARCH -> {
                    drawCircle(
                        color = color,
                        radius = 5.4f,
                        center = Offset(10.6f, 10.6f),
                        style = stroke,
                    )
                    drawLine(
                        color = color,
                        start = Offset(14.7f, 14.7f),
                        end = Offset(19.4f, 19.4f),
                        strokeWidth = 1.7f,
                        cap = StrokeCap.Round,
                    )
                }

                DockGlyph.DOWNLOAD -> {
                    drawLine(
                        color = color,
                        start = Offset(12f, 4.6f),
                        end = Offset(12f, 13.8f),
                        strokeWidth = 1.7f,
                        cap = StrokeCap.Round,
                    )
                    val chevron = Path().apply {
                        moveTo(7.6f, 10.2f)
                        lineTo(12f, 14.6f)
                        lineTo(16.4f, 10.2f)
                    }
                    drawPath(chevron, color = color, style = stroke)
                    val tray = Path().apply {
                        moveTo(4.8f, 16.4f)
                        lineTo(4.8f, 18.4f)
                        arcTo(
                            rect = Rect(4.8f, 16.6f, 8.4f, 20.2f),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                        lineTo(17.4f, 20.2f)
                        arcTo(
                            rect = Rect(15.6f, 16.6f, 19.2f, 20.2f),
                            startAngleDegrees = 90f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                        lineTo(19.2f, 16.4f)
                    }
                    drawPath(tray, color = color, style = stroke)
                }

                DockGlyph.BELL -> {
                    val body = Path().apply {
                        moveTo(5.4f, 16.6f)
                        lineTo(6.5f, 9.4f)
                        cubicTo(6.9f, 5.8f, 8.9f, 4.2f, 12f, 4.2f)
                        cubicTo(15.1f, 4.2f, 17.1f, 5.8f, 17.5f, 9.4f)
                        lineTo(18.6f, 16.6f)
                        close()
                    }
                    drawPath(body, color = color, style = stroke)
                    drawArc(
                        color = color,
                        startAngle = 17f,
                        sweepAngle = 146f,
                        useCenter = false,
                        topLeft = Offset(10f, 16.7f),
                        size = Size(4f, 4f),
                        style = stroke,
                    )
                }
            }
        }
    }
}
