/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/settings_search_target.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class SettingsSearchMatch(
    val title: String,
    val id: String? = null,
) {
    var revealed: Boolean = false
}

val LocalSettingsSearchMatch = compositionLocalOf<SettingsSearchMatch?> { null }

@Composable
fun ProvideSettingsSearchTarget(
    title: String,
    id: String? = null,
    content: @Composable () -> Unit,
) {
    val match = remember(title, id) { SettingsSearchMatch(title = title, id = id) }
    CompositionLocalProvider(LocalSettingsSearchMatch provides match) {
        content()
    }
}

@Composable
fun SettingsSearchReveal(
    title: String,
    id: String? = null,
    onlyById: Boolean = false,
    focus: Boolean = false,
    buildRow: @Composable (FocusRequester?) -> Unit,
) {
    val match = LocalSettingsSearchMatch.current
    val matches = match != null && if (match.id == null) {
        !onlyById && title == match.title
    } else {
        id == match.id
    }
    if (!matches || match == null) {
        buildRow(null)
        return
    }

    val focusRequester = remember(focus) { if (focus) FocusRequester() else null }
    var highlighted by remember { mutableStateOf(false) }

    LaunchedEffect(match) {
        if (match.revealed) return@LaunchedEffect
        match.revealed = true
        runCatching { focusRequester?.requestFocus() }
        highlighted = true
        delay(1000L)
        highlighted = false
    }

    val accent = SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
    val reduceMotion = !AnimationPrefs.listAnimations
    val highlightColor by animateColorAsState(
        targetValue = if (highlighted) accent.copy(alpha = 0.18f) else Color.Transparent,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 260),
        label = "settings_search_highlight",
    )

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(highlightColor)
            .let { mod -> if (focusRequester != null) mod.focusRequester(focusRequester) else mod }
            .testTag("settings_search_highlight"),
    ) {
        buildRow(focusRequester)
    }
}
