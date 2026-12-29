/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_focusable.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.material3.Text
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Visual style of the D-pad focus highlight.
 */
enum class TvFocusVariant {
    /** White outline + translucent tint box — default for buttons, rows, and tiles. */
    BOX,

    /** White rounded pill — nav items, action buttons, menu rows. */
    PILL,

    /** Accent border + translucent accent fill — settings / provider list rows. */
    ROW,

    /** Poster "float" — scale up + lift + deep drop shadow + outer white outline. */
    FLOAT,

    /** No focus highlight. */
    NONE,
}

private const val LONG_PRESS_TIMEOUT_MS = 500L
private const val ACTIVATE_DEDUPE_MS = 250L

/**
 * D-pad + touch focusable wrapper for Android TV UI components: highlights
 * while focused, scrolls itself into view cleanly, enforces >=48.dp touch
 * targets, supports long-press OK hold vs KeyDown/KeyUp activation, and
 * respects [TvRoutePopGuard].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvFocusable(
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    waitForKeyUp: Boolean = false,
    requireKeyDown: Boolean = false,
    autofocus: Boolean = false,
    scale: Float = 1.08f,
    focusLabel: String? = null,
    foregroundHighlight: Boolean = false,
    variant: TvFocusVariant = TvFocusVariant.BOX,
    focusRequester: FocusRequester = remember { FocusRequester() },
    semanticLabel: String? = null,
    isButton: Boolean = true,
    borderRadius: Dp = 10.dp,
    testTag: String? = null,
    enabled: Boolean = true,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var lastActivateMs by remember { mutableLongStateOf(0L) }
    var okHeld by remember { mutableStateOf(false) }
    var longPressFired by remember { mutableStateOf(false) }
    var longPressJob by remember { mutableStateOf<Job?>(null) }

    val scope = rememberCoroutineScope()
    val bringIntoView = remember { BringIntoViewRequester() }
    val interactionSource = remember { MutableInteractionSource() }

    fun cancelLongPress() {
        longPressJob?.cancel()
        longPressJob = null
    }

    fun activate() {
        if (!enabled || TvRoutePopGuard.suppressActivate) return
        val now = System.currentTimeMillis()
        if (now - lastActivateMs < ACTIVATE_DEDUPE_MS) return
        lastActivateMs = now
        onTap()
    }

    DisposableEffect(Unit) {
        onDispose { cancelLongPress() }
    }

    LaunchedEffect(autofocus) {
        if (autofocus) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val targetScale = when {
        !focused -> 1.0f
        variant == TvFocusVariant.NONE -> 1.0f
        variant == TvFocusVariant.ROW -> 1.0f
        variant == TvFocusVariant.PILL -> if (scale == 1.08f) 1.04f else scale
        else -> scale
    }
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (variant == TvFocusVariant.FLOAT) {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(durationMillis = 120)
        },
        label = "tv_focus_scale",
    )

    val pillBg by animateColorAsState(
        targetValue = if (focused && variant == TvFocusVariant.PILL) Color.White else Color.Transparent,
        animationSpec = tween(durationMillis = 140),
        label = "tv_pill_bg",
    )

    val shape = RoundedCornerShape(
        if (variant == TvFocusVariant.PILL) 14.dp else borderRadius,
    )

    val navMod = modifier
        .zIndex(if (focused) 1f else 0f)
        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
        .let { if (testTag != null) it.testTag(testTag) else it }
        .tvRowNavTarget(focusRequester, focused)
        .bringIntoViewRequester(bringIntoView)
        .focusRequester(focusRequester)
        .onFocusChanged { state ->
            val nowFocused = state.isFocused
            focused = nowFocused
            if (nowFocused) {
                scope.launch {
                    runCatching { bringIntoView.bringIntoView() }
                }
            } else {
                okHeld = false
                cancelLongPress()
            }
        }
        .onPreviewKeyEvent { keyEvent ->
            if (!enabled || !keyEvent.key.isTvOkKey()) return@onPreviewKeyEvent false
            val waitUp = onLongPress != null || waitForKeyUp || requireKeyDown
            when (keyEvent.type) {
                KeyEventType.KeyDown -> {
                    if (!waitUp) {
                        activate()
                        true
                    } else {
                        okHeld = true
                        longPressFired = false
                        cancelLongPress()
                        if (onLongPress != null) {
                            longPressJob = scope.launch {
                                delay(LONG_PRESS_TIMEOUT_MS)
                                if (okHeld) {
                                    longPressFired = true
                                    onLongPress.invoke()
                                }
                            }
                        }
                        true
                    }
                }

                KeyEventType.KeyUp -> {
                    if (!waitUp) return@onPreviewKeyEvent false
                    val receivedPress = okHeld
                    okHeld = false
                    cancelLongPress()
                    if (requireKeyDown && !receivedPress) return@onPreviewKeyEvent true
                    if (!longPressFired) activate()
                    true
                }

                else -> waitUp
            }
        }
        .focusable(enabled = enabled, interactionSource = interactionSource)
        .semantics(mergeDescendants = true) {
            this.focused = focused
            if (semanticLabel != null) {
                contentDescription = semanticLabel
            }
            if (isButton) {
                role = Role.Button
            }
        }
        .combinedClickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(bounded = true),
            onClick = { activate() },
            onLongClick = onLongPress,
        )

    Box(
        modifier = navMod.graphicsLayer {
            scaleX = animatedScale
            scaleY = animatedScale
        },
        contentAlignment = Alignment.Center,
    ) {
        val boxModifier = when (variant) {
            TvFocusVariant.NONE -> Modifier
            TvFocusVariant.BOX -> {
                val useForeground = foregroundHighlight || scale == 1.0f
                if (focused && !useForeground) {
                    Modifier
                        .shadow(14.dp, shape = shape, clip = false)
                        .background(Color.White.copy(alpha = 0.08f), shape)
                        .border(2.5.dp, Color.White, shape)
                } else {
                    Modifier
                }
            }

            TvFocusVariant.PILL -> {
                val base = Modifier.background(pillBg, shape)
                if (focused && targetScale > 1.0f) {
                    base.shadow(22.dp, shape = shape, clip = false)
                } else {
                    base
                }
            }

            TvFocusVariant.ROW -> Modifier.clip(shape)

            TvFocusVariant.FLOAT -> {
                if (focused) {
                    Modifier
                        .shadow(22.dp, shape = shape, clip = false)
                        .border(3.dp, Color.White, shape)
                } else {
                    Modifier
                }
            }
        }

        Box(modifier = boxModifier) {
            content(focused)

            if (variant == TvFocusVariant.BOX && focused && (foregroundHighlight || scale == 1.0f)) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.White.copy(alpha = 0.08f), shape)
                        .border(2.5.dp, Color.White, shape),
                )
            }

            if (variant == TvFocusVariant.ROW && focused) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(AppColors.accent.copy(alpha = 0.10f), shape)
                        .border(2.dp, AppColors.accent.copy(alpha = 0.55f), shape),
                )
            }

            if (focusLabel != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(6.dp)
                        .background(
                            if (focused) Color.White else Color.Transparent,
                            RoundedCornerShape(6.dp),
                        )
                        .padding(
                            horizontal = if (focused) 8.dp else 0.dp,
                            vertical = if (focused) 3.dp else 0.dp,
                        ),
                ) {
                    Text(
                        text = focusLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = AppText.caption.copy(
                            color = if (focused) Color.Black else Color.White,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
    }
}
