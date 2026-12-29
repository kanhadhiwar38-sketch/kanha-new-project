/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/floating_glass_header.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.theme.AppText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

val useMobileGlassHeader: Boolean
    get() = !sl.isRegistered<InjectorAppMode>() || !sl.get<InjectorAppMode>().isTv

data class FloatingGlassStyle(
    val settings: LiquidNavGlassSettings,
    val quality: GlassQuality,
    val foreground: Color,
    val accent: Color,
)

@Composable
fun resolveFloatingGlassStyle(scrollProgress: Float = 0f): FloatingGlassStyle {
    val navPrefs = sl.getOrNull<NavPrefs>()
    val glassTint = (navPrefs?.glassTint ?: NavPrefs.DEFAULT_GLASS_TINT).toFloat()
    val glassVisibility = (navPrefs?.glassVisibility ?: 0.0).toFloat()
    val glassQuality = navPrefs?.glassQuality ?: NavPrefs.DEFAULT_GLASS_QUALITY
    val glassBlurEnabled = navPrefs?.glassBlurEnabled ?: true
    val scrollTint = if (scrollProgress >= 0.5f) 0.14f else 0f
    val effectiveVisibility = (glassVisibility + scrollTint).coerceIn(0f, 1f)
    val baseGlass = liquidNavGlassSettings(
        tint = glassTint,
        extraBlur = glassBlurEnabled,
        glassVisibility = effectiveVisibility,
    )
    val scheme = MaterialTheme.colorScheme
    val accent = SettingsPresentationHelper.accent(scheme.background)
    val tintedColor = accent.copy(alpha = 0.06f).compositeOver(baseGlass.glassColor)
    return FloatingGlassStyle(
        settings = baseGlass.copy(glassColor = tintedColor),
        quality = glassQuality,
        foreground = scheme.onSurface,
        accent = accent,
    )
}

@Composable
fun FloatingGlassTopScrim(
    scrollProgress: Float,
    modifier: Modifier = Modifier,
    height: Dp? = null,
    color: Color? = null,
    featherOnly: Boolean = false,
) {
    val progress = scrollProgress.coerceIn(0f, 1f)
    if (progress <= 0.001f) return
    val base = color ?: MaterialTheme.colorScheme.surface
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val totalHeight = height ?: (statusTop + 76.dp)
    val brush = if (featherOnly) {
        Brush.verticalGradient(
            0f to base.copy(alpha = 0.94f * progress),
            0.48f to base.copy(alpha = 0.45f * progress),
            1f to base.copy(alpha = 0f),
        )
    } else {
        Brush.verticalGradient(
            0f to base.copy(alpha = 0.92f * progress),
            0.58f to base.copy(alpha = 0.56f * progress),
            1f to base.copy(alpha = 0f),
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(totalHeight)
            .background(brush),
    )
}

@Composable
private fun GlassSurfaceBox(
    shape: Shape,
    modifier: Modifier = Modifier,
    scrollProgress: Float = 0f,
    padding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val style = resolveFloatingGlassStyle(scrollProgress)
    val scheme = MaterialTheme.colorScheme
    val useGlass = GlassPrefs.glass && !PerformancePrefs.enabled
    val seeThrough = !GlassPrefs.glass && !PerformancePrefs.enabled
    val bgColor = when {
        useGlass -> style.settings.glassColor
        seeThrough -> Color.Black.copy(alpha = 0.5f)
        else -> scheme.surfaceContainerHigh
    }
    val borderColor = if (useGlass) {
        Color.White.copy(alpha = 0.16f)
    } else {
        scheme.onSurface.copy(alpha = if (seeThrough) 0.16f else 0.08f)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(width = 0.5.dp, color = borderColor, shape = shape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun FloatingGlassCircleButton(
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
    iconColor: Color? = null,
    iconSize: Dp = 20.dp,
    size: Dp = 44.dp,
    scrollProgress: Float = 0f,
    testTagName: String = "floating_glass_circle_button",
    child: (@Composable () -> Unit)? = null,
) {
    val style = resolveFloatingGlassStyle(scrollProgress)
    val fg = iconColor ?: style.foreground
    val effectiveFg = if (onClick == null) fg.copy(alpha = 0.42f) else fg
    GlassSurfaceBox(
        shape = CircleShape,
        scrollProgress = scrollProgress,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .clickable(
                enabled = onClick != null,
                role = Role.Button,
                onClick = { onClick?.invoke() },
            )
            .testTag(testTagName),
    ) {
        Box(
            modifier = Modifier.align(Alignment.Center).alpha(if (onClick == null) 0.6f else 1f),
            contentAlignment = Alignment.Center,
        ) {
            if (child != null) {
                child()
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = effectiveFg,
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}

@Composable
fun FloatingGlassClusterAction(
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
    iconColor: Color? = null,
    iconSize: Dp = 21.dp,
    scrollProgress: Float = 0f,
    testTagName: String = "floating_glass_cluster_action",
    child: (@Composable () -> Unit)? = null,
) {
    val style = resolveFloatingGlassStyle(scrollProgress)
    val fg = iconColor ?: style.foreground
    val effectiveFg = if (onClick == null) fg.copy(alpha = 0.42f) else fg
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(width = 40.dp, height = 42.dp)
            .clip(CircleShape)
            .clickable(
                enabled = onClick != null,
                role = Role.Button,
                onClick = { onClick?.invoke() },
            )
            .testTag(testTagName),
        contentAlignment = Alignment.Center,
    ) {
        if (child != null) {
            child()
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = effectiveFg,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
fun FloatingGlassActionGroup(
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    scrollProgress: Float = 0f,
    padding: PaddingValues = PaddingValues(horizontal = 2.dp),
    content: @Composable RowScope.() -> Unit,
) {
    GlassSurfaceBox(
        shape = RoundedCornerShape(height / 2),
        scrollProgress = scrollProgress,
        padding = padding,
        modifier = modifier.height(height),
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
fun FloatingGlassPill(
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    cornerRadius: Dp = height / 2,
    padding: PaddingValues = PaddingValues(0.dp),
    scrollProgress: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    GlassSurfaceBox(
        shape = RoundedCornerShape(cornerRadius),
        scrollProgress = scrollProgress,
        padding = padding,
        modifier = modifier.height(height),
        content = content,
    )
}

@Composable
fun FloatingGlassHeaderBar(
    modifier: Modifier = Modifier,
    title: String? = null,
    titleContent: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    showBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    scrollProgress: Float = 0f,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val hasTitle = title != null || titleContent != null

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = statusTop)
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            leading != null -> leading()
            showBack -> FloatingGlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                iconSize = 19.dp,
                contentDescription = "Back",
                scrollProgress = scrollProgress,
                onClick = onBack,
                testTagName = "floating_glass_back_button",
            )
        }
        if ((leading != null || showBack) && hasTitle) {
            Spacer(modifier = Modifier.width(12.dp))
        }
        if (hasTitle) {
            Box(modifier = Modifier.weight(1f)) {
                if (titleContent != null) {
                    titleContent()
                } else if (title != null) {
                    Text(
                        text = title,
                        style = AppText.barTitle.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        if (actions != null) {
            if (hasTitle) Spacer(modifier = Modifier.width(12.dp))
            FloatingGlassActionGroup(
                scrollProgress = scrollProgress,
                content = actions,
            )
        }
    }
}

class FloatingGlassScrollHide {
    private val _hidden = MutableStateFlow(false)
    val hidden: StateFlow<Boolean> = _hidden.asStateFlow()

    fun onScroll(scrollOffsetPx: Float, scrollDeltaPx: Float) {
        when (GlassPrefs.barMode) {
            BarMode.PINNED -> _hidden.value = false
            BarMode.STICKY -> _hidden.value = scrollOffsetPx > TOP_ZONE
            BarMode.FLOATING -> {
                if (scrollOffsetPx <= TOP_ZONE) {
                    _hidden.value = false
                } else if (scrollDeltaPx > 3f) {
                    _hidden.value = true
                } else if (scrollDeltaPx < -3f) {
                    _hidden.value = false
                }
            }
        }
    }

    companion object {
        private const val TOP_ZONE = 56f
    }
}

@Composable
fun FloatingGlassHideOnScroll(
    hide: StateFlow<Boolean>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val isHidden by hide.collectAsState()
    AnimatedVisibility(
        visible = !isHidden,
        enter = slideInVertically(initialOffsetY = { -it }),
        exit = slideOutVertically(targetOffsetY = { -it }),
        modifier = modifier,
    ) {
        Column { content() }
    }
}
