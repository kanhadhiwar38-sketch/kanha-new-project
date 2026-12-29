/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/onboarding/bankai_splash.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.onboarding

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.brand.ZangetsuMark
import com.example.core.theme.AppColors
import kotlin.math.PI
import kotlin.math.pow

/**
 * Bankai cut-in splash animation migrating `lib/features/onboarding/bankai_splash.dart`.
 */
@Composable
fun BankaiSplash(
    progress: Float,
    size: Dp = 280.dp,
    modifier: Modifier = Modifier,
) {
    val accent = AppColors.accent
    Canvas(modifier = modifier.size(size)) {
        val t = progress.coerceIn(0f, 1f)
        val scaleFactor = this.size.minDimension / ZangetsuMark.SIDE

        scale(scaleX = scaleFactor, scaleY = scaleFactor, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            val slashT = interval(t, 0.34f, 0.70f)
            if (slashT > 0f) {
                val p = easeOutExpo(slashT)
                val half = ZangetsuMark.SIDE / 2f
                translate(left = half, top = half) {
                    rotate(degrees = ZangetsuMark.BLADE_ANGLE_DEG, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                        val edge = -620f + 1240f * p
                        clipRect(left = -700f, top = -700f, right = edge, bottom = 700f) {
                            rotate(
                                degrees = -ZangetsuMark.BLADE_ANGLE_DEG,
                                pivot = androidx.compose.ui.geometry.Offset.Zero,
                            ) {
                                translate(left = -half, top = -half) {
                                    drawPath(ZangetsuMark.slash, color = accent)
                                    val wake = easeOutCubic(interval(t, 0.42f, 0.96f))
                                    if (wake > 0f) {
                                        drawPath(
                                            path = ZangetsuMark.crescent,
                                            color = Color.White.copy(alpha = wake),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val settleT = interval(t, 0.46f, 0.94f)
            if (settleT > 0f) {
                val b = easeOutCubic(settleT)
                val rad = ZangetsuMark.BLADE_ANGLE_DEG * (PI / 180.0)
                val bx = kotlin.math.cos(rad).toFloat()
                val by = kotlin.math.sin(rad).toFloat()
                val offset = -240f * (1f - b)
                translate(left = bx * offset, top = by * offset) {
                    drawPath(
                        path = ZangetsuMark.blade,
                        color = Color.White.copy(alpha = interval(t, 0.46f, 0.68f)),
                    )
                }
            }

            val flashT = interval(t, 0.36f, 0.56f)
            if (flashT > 0f) {
                val f = 1f - flashT
                val half = ZangetsuMark.SIDE / 2f
                translate(left = half, top = half) {
                    rotate(degrees = ZangetsuMark.BLADE_ANGLE_DEG, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            val glowPaint = AndroidPaint().apply {
                                isAntiAlias = true
                                color = Color(0xFFFFE6E6).copy(alpha = 0.22f * f * f).toArgb()
                                maskFilter = BlurMaskFilter(40f, BlurMaskFilter.Blur.NORMAL)
                            }
                            nc.drawRect(-700f, -40f, 700f, 40f, glowPaint)
                            val linePaint = AndroidPaint().apply {
                                isAntiAlias = true
                                color = Color.White.copy(alpha = 0.95f * f).toArgb()
                                strokeWidth = 1f + 3f * f
                                style = AndroidPaint.Style.STROKE
                            }
                            nc.drawLine(-500f, 0f, 500f, 0f, linePaint)
                        }
                    }
                }
            }

            val glow = interval(t, 0.04f, 0.40f)
            if (glow > 0f) {
                val pulse = kotlin.math.sin(glow * PI).toFloat()
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    val accentGlow = AndroidPaint().apply {
                        isAntiAlias = true
                        color = accent.copy(alpha = 0.14f * pulse).toArgb()
                        maskFilter = BlurMaskFilter(24f, BlurMaskFilter.Blur.NORMAL)
                    }
                    nc.drawPath(ZangetsuMark.slash.asAndroidPath(), accentGlow)
                }
            }
        }
    }
}

private fun interval(t: Float, start: Float, end: Float): Float {
    if (end <= start) return 1f
    return ((t - start) / (end - start)).coerceIn(0f, 1f)
}

private fun easeOutCubic(x: Float): Float {
    val inv = 1f - x.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}

private fun easeOutExpo(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return if (c >= 1f) 1f else 1f - 2f.pow(-10f * c)
}
