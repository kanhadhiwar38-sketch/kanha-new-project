/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/ink_slash.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.example.core.theme.AppText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private data class Bristle(
    val front: Float,
    val back: Float,
    val streak: Float,
)

private data class InkDrop(
    val ahead: Float,
    val across: Float,
    val radius: Float,
)

data class InkSlashRequest(
    val id: Long,
    val label: String,
    val onCovered: suspend () -> Unit,
) {
    /** Set by the overlay once [onCovered] has been invoked. */
    @Volatile
    var covered: Boolean = false
}

/**
 * Coordinates the full-screen ink-slash transition overlay when switching
 * between Streaming / Manga / Novel content modes.
 */
object InkSlashController {
    private var nextId = 0L
    private val _active = MutableStateFlow<InkSlashRequest?>(null)
    val active: StateFlow<InkSlashRequest?> = _active.asStateFlow()

    @Volatile
    private var playing = false

    suspend fun play(
        label: String,
        reduceMotion: Boolean = PerformancePrefs.enabled,
        onCovered: suspend () -> Unit,
    ) {
        if (playing || reduceMotion) {
            runCatching { onCovered() }
            return
        }
        playing = true
        val request = InkSlashRequest(
            id = ++nextId,
            label = label,
            onCovered = onCovered,
        )
        _active.value = request
        // Safety net: if the overlay is not mounted (or its animation never
        // runs), onCovered would never fire and `playing` would stick
        // forever, silently swallowing the mode switch. The overlay covers
        // at ~400ms, so 1500ms without coverage means it is not running:
        // apply the switch uncovered and release the controller.
        watchdogScope.launch {
            delay(1_500L)
            if (_active.value?.id == request.id && !request.covered) {
                request.covered = true
                runCatching { request.onCovered() }
                finish(request.id)
            }
        }
    }

    private val watchdogScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
    )

    internal fun finish(id: Long) {
        if (_active.value?.id == id) {
            _active.value = null
            playing = false
        }
    }
}

private val inkColor = Color(0xFF08080A)
private const val STROKE_ANGLE_RAD = -1.05f
private const val STROKE_ANGLE_DEG = -60.16f
private const val TIP_PX = 26f

private val bristles: List<Bristle> by lazy {
    val r = Random(77)
    List(230) { i ->
        Bristle(
            front = 0.1f + 0.05f * sin(i * 0.055f) + 0.03f * sin(i * 0.17f + 2f) +
                0.05f * r.nextFloat().pow(2f),
            back = 0.12f + 0.06f * sin(i * 0.05f + 1f) + 0.035f * sin(i * 0.21f) +
                0.16f * r.nextFloat().pow(3f),
            streak = r.nextFloat(),
        )
    }
}

private val inkDrops: List<InkDrop> by lazy {
    val r = Random(5)
    List(36) {
        InkDrop(
            ahead = r.nextFloat() * 85f - 25f,
            across = r.nextFloat() - 0.5f,
            radius = 0.8f + r.nextFloat() * r.nextFloat() * 6f,
        )
    }
}

@Composable
fun InkSlashOverlay(modifier: Modifier = Modifier) {
    val request by InkSlashController.active.collectAsState()
    val current = request ?: return

    val progress = remember(current.id) { Animatable(0f) }
    val easeInOutCubic = remember { CubicBezierEasing(0.65f, 0f, 0.35f, 1f) }

    LaunchedEffect(current.id) {
        try {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 400, easing = easeInOutCubic),
            )
            current.covered = true
            withTimeoutOrNull(700L) {
                runCatching { current.onCovered() }
            }
            delay(48L)
            progress.animateTo(
                targetValue = 2f,
                animationSpec = tween(durationMillis = 400, easing = easeInOutCubic),
            )
        } finally {
            InkSlashController.finish(current.id)
        }
    }

    val p = progress.value
    val labelAlpha = (1f - (abs(p - 1f) - 0.02f) / 0.16f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            // Swallow touches while the slash covers the screen so a second
            // dock tap cannot land mid-transition.
            .pointerInput(current.id) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (p <= 0f || p >= 2f) return@Canvas
            val cosA = abs(cos(STROKE_ANGLE_RAD))
            val sinA = abs(sin(STROKE_ANGLE_RAD))
            val length = size.width * cosA + size.height * sinA + 2f * TIP_PX
            val width = size.width * sinA + size.height * cosA
            val start = -length / 2f
            val head = min(p, 1f)
            val tail = max(p - 1f, 0f)
            val lane = width / bristles.size

            translate(left = size.width / 2f, top = size.height / 2f) {
                rotate(degrees = STROKE_ANGLE_DEG, pivot = Offset.Zero) {
                    val path = Path()
                    val half = lane / 2f + 0.9f
                    for (i in bristles.indices) {
                        val b = bristles[i]
                        val y = -width / 2f + (i + 0.5f) * lane
                        val to = start + (head * 1.35f - b.front) * length
                        val from = max(start, start + (tail * 1.5f - b.back) * length)
                        if (to <= from) continue
                        val tip = min(TIP_PX, (to - from) / 2f)
                        val l = from + if (from > start) tip else 0f
                        val r = to - tip
                        path.moveTo(from, y)
                        path.lineTo(l, y - half)
                        path.lineTo(r, y - half)
                        path.lineTo(to, y)
                        path.lineTo(r, y + half)
                        path.lineTo(l, y + half)
                        path.close()

                        if (b.streak > 0.8f && to - from > 220f) {
                            drawLine(
                                color = Color(0x0AFFFFFF),
                                start = Offset(from + 90f * b.streak, y),
                                end = Offset(to - 110f * b.streak, y),
                                strokeWidth = 1.1f,
                            )
                        }
                    }
                    drawPath(path = path, color = inkColor)

                    if (p < 1f) {
                        val front = start + (head * 1.35f - 0.1f) * length
                        for (d in inkDrops) {
                            drawCircle(
                                color = inkColor,
                                radius = d.radius,
                                center = Offset(front + d.ahead, d.across * width),
                            )
                        }
                    }
                }
            }
        }

        if (labelAlpha > 0f) {
            Text(
                text = current.label,
                textAlign = TextAlign.Center,
                style = AppText.title.copy(
                    color = Color(0xFFF5F3EC),
                    fontSize = 42.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                modifier = Modifier.graphicsLayer { alpha = labelAlpha },
            )
        }
    }
}
