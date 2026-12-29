/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/settings_scaffold.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 * Note: SettingsSearchList does not exist in Kotlin yet, so body receives
 * PaddingValues to apply as LazyColumn contentPadding.
 */
package com.example.features.settings

import android.content.Context
import android.provider.Settings
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.theme.AppText
import com.example.core.ui.FloatingGlassActionGroup
import com.example.core.ui.FloatingGlassCircleButton
import com.example.core.ui.FloatingGlassHideOnScroll
import com.example.core.ui.FloatingGlassPill
import com.example.core.ui.FloatingGlassScrollHide
import com.example.core.ui.PerformancePrefs
import com.example.core.ui.SettingsAppBar
import com.example.core.ui.SettingsPresentation

val useMobileSettings: Boolean
    get() = !sl.isRegistered<InjectorAppMode>() || !sl.get<InjectorAppMode>().isTv

/** Follows system reduce-motion and Performance mode only. */
fun settingsAnimationsEnabled(context: Context): Boolean =
    !PerformancePrefs.enabled &&
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) != 0f

/** Height of the solid app bar below the status bar. */
private val BarHeight = 60.dp

/**
 * The mobile header shares the scroll position of the body, including
 * reorderable lists. TV callers keep a plain scaffold.
 *
 * [body] must apply the given padding (LazyColumn: as contentPadding).
 * [actions] are icon actions (FloatingGlassClusterAction on mobile);
 * [textActions] are text buttons etc. that need a free-width pill.
 */
@Composable
fun SettingsScaffold(
    title: String,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
    textActions: (@Composable RowScope.() -> Unit)? = null,
    floatingActions: (@Composable () -> Unit)? = null,
    topOverlay: (@Composable () -> Unit)? = null,
    overlayExiting: Boolean = false,
    showBack: Boolean = true,
    onBack: (() -> Unit)? = null,
    backgroundColor: Color? = null,
    onScroll: ((offsetDp: Float, deltaDp: Float) -> Unit)? = null,
    constrainWidth: Boolean = true,
    body: @Composable (PaddingValues) -> Unit,
) {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val back: () -> Unit = onBack ?: {
        if (dispatcher?.hasEnabledCallbacks() == true) dispatcher.onBackPressed()
    }

    if (!useMobileSettings) {
        Scaffold(
            modifier = modifier,
            containerColor = backgroundColor ?: MaterialTheme.colorScheme.background,
            topBar = {
                SettingsAppBar(
                    title = title,
                    showBack = showBack,
                    onBack = back,
                    actions = actions ?: textActions,
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) { body(PaddingValues(0.dp)) }
        }
        return
    }

    val density = LocalDensity.current.density
    // Scroll position in dp: drives the header fade and hide-on-scroll.
    var scrollOffset by rememberSaveable { mutableFloatStateOf(0f) }
    val hide = remember { FloatingGlassScrollHide() }
    // While the search bar is open the header stays put.
    val overlayOpen by rememberUpdatedState(topOverlay != null)
    val currentOnScroll by rememberUpdatedState(onScroll)
    val connection = remember(density) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val delta = -consumed.y / density
                // Leftover downward drag means the list is at its top.
                val next = if (available.y > 0f) 0f else (scrollOffset + delta).coerceAtLeast(0f)
                if (delta != 0f || next != scrollOffset) {
                    scrollOffset = next
                    if (!overlayOpen) hide.onScroll(next, delta)
                    currentOnScroll?.invoke(next, delta)
                }
                return Offset.Zero
            }
        }
    }

    SettingsPresentation {
        SettingsControls {
            val surface = MaterialTheme.colorScheme.surface
            val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            Scaffold(
                modifier = modifier,
                containerColor = surface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    Box(
                        modifier = Modifier.fillMaxSize().nestedScroll(connection),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(
                            if (constrainWidth) {
                                Modifier.widthIn(max = 720.dp).fillMaxSize()
                            } else {
                                Modifier.fillMaxSize()
                            },
                        ) {
                            val bottomInset =
                                WindowInsets.navigationBars.asPaddingValues()
                                    .calculateBottomPadding()
                            body(PaddingValues(top = topInset + BarHeight, bottom = bottomInset))
                        }
                    }
                    // The list scrolls under a soft fade, and the whole bar
                    // slides away on scroll down.
                    FloatingGlassHideOnScroll(
                        hide = hide.hidden,
                        modifier = Modifier.align(Alignment.TopCenter),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                    val p = (scrollOffset / 48f).coerceIn(0f, 1f)
                                    val height = size.height + 22.dp.toPx()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to surface.copy(alpha = 0.97f * p),
                                            0.72f to surface.copy(alpha = 0.9f * p),
                                            1f to surface.copy(alpha = 0f),
                                            startY = 0f,
                                            endY = height,
                                        ),
                                        size = Size(size.width, height),
                                    )
                                }
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(
                                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                                    ),
                                )
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            if (topOverlay == null || overlayExiting) {
                                SettingsFloatingControls(
                                    title = title,
                                    titleFadeIn = overlayExiting,
                                    showBack = showBack,
                                    onBack = back,
                                    actions = actions,
                                    textActions = textActions,
                                    floatingActions = floatingActions,
                                )
                            }
                            topOverlay?.invoke()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsFloatingControls(
    title: String,
    titleFadeIn: Boolean,
    showBack: Boolean,
    onBack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)?,
    textActions: (@Composable RowScope.() -> Unit)?,
    floatingActions: (@Composable () -> Unit)?,
) {
    // Fade the title in when search has just closed over it.
    val titleAlpha = remember { Animatable(if (titleFadeIn) 0f else 1f) }
    LaunchedEffect(Unit) { titleAlpha.animateTo(1f, tween(220)) }

    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            FloatingGlassCircleButton(
                icon = Icons.Rounded.ArrowBackIosNew,
                iconSize = 19.dp,
                contentDescription = stringResource(R.string.back),
                onClick = onBack,
            )
        }
        Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = AppText.largeTitle.copy(
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                color = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier
                .weight(1f)
                .padding(start = if (showBack) 14.dp else 4.dp)
                .alpha(titleAlpha.value),
        )
        when {
            floatingActions != null -> floatingActions()
            actions != null -> FloatingGlassActionGroup(content = actions)
            textActions != null -> FloatingGlassPill(
                height = 48.dp,
                cornerRadius = 24.dp,
                padding = PaddingValues(horizontal = 6.dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    content = textActions,
                )
            }
        }
    }
}
