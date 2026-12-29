/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_row_list_nav.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.abs

/**
 * Registry entry for a focusable item participating in [TvRowListNav]
 * row-aware Up/Down D-pad navigation.
 */
class TvRowNavNode(
    val requester: FocusRequester,
) {
    var bounds: Rect = Rect.Zero
    var isFocused: Boolean = false
}

class TvRowNavRegistry {
    private val nodes = LinkedHashSet<TvRowNavNode>()

    fun register(node: TvRowNavNode) {
        nodes.add(node)
    }

    fun unregister(node: TvRowNavNode) {
        nodes.remove(node)
    }

    fun moveVertical(down: Boolean): Boolean {
        val current = nodes.firstOrNull { it.isFocused } ?: return false
        val from = current.bounds
        if (from.isEmpty) return false

        val others = nodes.filter { it !== current && !it.bounds.isEmpty }
        val ahead = if (down) {
            others.filter { it.bounds.top >= from.bottom - 2f }
        } else {
            others.filter { it.bounds.bottom <= from.top + 2f }
        }
        if (ahead.isEmpty()) return false

        val nearest = ahead.reduce { a, b ->
            if (down) {
                if (a.bounds.top <= b.bounds.top) a else b
            } else {
                if (a.bounds.bottom >= b.bounds.bottom) a else b
            }
        }
        val row = ahead.filter {
            it.bounds.top < nearest.bounds.bottom && it.bounds.bottom > nearest.bounds.top
        }
        if (row.isEmpty()) return false

        val centerX = from.center.x
        val target = row.reduce { a, b ->
            if (abs(a.bounds.center.x - centerX) <= abs(b.bounds.center.x - centerX)) a else b
        }
        return runCatching {
            target.requester.requestFocus()
            true
        }.getOrDefault(false)
    }
}

val LocalTvRowNavRegistry = androidx.compose.runtime.compositionLocalOf<TvRowNavRegistry?> { null }

/**
 * Makes D-pad Up/Down inside [content] step to the next row of controls,
 * wherever on that row they sit (so lists whose headers/items place buttons
 * on opposite edges stay completely navigable).
 */
@Composable
fun TvRowListNav(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val registry = remember { TvRowNavRegistry() }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalTvRowNavRegistry provides registry,
    ) {
        Box(
            modifier = modifier.onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val down = event.key == Key.DirectionDown
                val up = event.key == Key.DirectionUp
                if (!down && !up) return@onPreviewKeyEvent false
                registry.moveVertical(down = down)
            },
        ) {
            content()
        }
    }
}

/** Attaches a focusable item to an enclosing [TvRowListNav], if present. */
@Composable
fun Modifier.tvRowNavTarget(
    requester: FocusRequester,
    focused: Boolean,
): Modifier {
    val registry = LocalTvRowNavRegistry.current ?: return this
    val node = remember(requester) { TvRowNavNode(requester) }
    node.isFocused = focused
    DisposableEffect(registry, node) {
        registry.register(node)
        onDispose { registry.unregister(node) }
    }
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            node.bounds = coords.boundsInRoot()
        }
    }
}
