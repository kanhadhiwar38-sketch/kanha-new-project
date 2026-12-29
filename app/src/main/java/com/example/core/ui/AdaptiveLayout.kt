/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/adaptive_layout.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import kotlin.math.max
import kotlin.math.min

/** Wide-screen helpers. Everything here is a no-op below [K_TABLET_SHORTEST_SIDE]. */
const val K_TABLET_SHORTEST_SIDE = 600f

/** Readable width for text-heavy pages (Detail) on a tablet. */
val K_TABLET_CONTENT_WIDTH = 640.dp

/** Wide enough for a two-pane page (a 10" tablet, or any tablet sideways). */
const val K_TABLET_WIDE_WIDTH = 840f

/** Content width of a wide-tablet page, centred; the gutter inside it is 32. */
const val K_WIDE_CONTENT_WIDTH = 1040f

private fun isTvActive(): Boolean =
    sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv

/** True on tablets and unfolded foldables. Uses the shortest side so a phone turned sideways never counts as a tablet. */
@Composable
fun isTabletLayout(): Boolean {
    if (isTvActive()) return false
    val config = LocalConfiguration.current
    val shortest = min(config.screenWidthDp, config.screenHeightDp)
    return shortest >= K_TABLET_SHORTEST_SIDE
}

@Composable
fun isWideTabletLayout(): Boolean {
    if (!isTabletLayout()) return false
    return LocalConfiguration.current.screenWidthDp >= K_TABLET_WIDE_WIDTH
}

/** Where a wide-tablet page's left edge sits (centred column + 32dp gutter). */
@Composable
fun wideSideInset(): Dp {
    val w = LocalConfiguration.current.screenWidthDp.toFloat()
    return (max(0f, (w - K_WIDE_CONTENT_WIDTH) / 2f) + 32f).dp
}

/** Centres [content] in a readable column on a tablet; renders full-width on a phone. */
@Composable
fun TabletColumn(
    modifier: Modifier = Modifier,
    maxWidth: Dp = K_TABLET_CONTENT_WIDTH,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!isTabletLayout()) {
        Box(modifier = modifier.fillMaxWidth(), content = content)
    } else {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier.widthIn(max = maxWidth),
                content = content,
            )
        }
    }
}
