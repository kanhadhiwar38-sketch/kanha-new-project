/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_smooth_scroll.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException

/**
 * Critically damped spring helpers for D-pad pages and rows so rapid
 * repeated key presses blend into one smooth glide rather than restarting
 * from a standstill on each press.
 */
object TvSmoothScrollDefaults {
    const val DEFAULT_STIFFNESS: Float = 150f

    fun springSpec(stiffness: Float = DEFAULT_STIFFNESS): SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = stiffness,
    )
}

class TvSmoothScrollController(
    val listState: LazyListState,
    val stiffness: Float = TvSmoothScrollDefaults.DEFAULT_STIFFNESS,
) {
    private val spec: SpringSpec<Float> = TvSmoothScrollDefaults.springSpec(stiffness)

    suspend fun animateBy(deltaPx: Float) {
        if (kotlin.math.abs(deltaPx) < 0.5f) return
        try {
            listState.animateScrollBy(deltaPx, animationSpec = spec)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Fallback jump if layout isn't measured yet
        }
    }

    suspend fun animateToItem(index: Int, scrollOffset: Int = 0) {
        try {
            listState.animateScrollToItem(index = index, scrollOffset = scrollOffset)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Ignore detached layout state
        }
    }
}

@Composable
fun rememberTvSmoothScrollController(
    listState: LazyListState = rememberLazyListState(),
    stiffness: Float = TvSmoothScrollDefaults.DEFAULT_STIFFNESS,
): TvSmoothScrollController = remember(listState, stiffness) {
    TvSmoothScrollController(listState = listState, stiffness = stiffness)
}
