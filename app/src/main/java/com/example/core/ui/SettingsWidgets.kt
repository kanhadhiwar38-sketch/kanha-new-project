/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/settings_widgets.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvBackHeader
import com.example.core.tv.TvListFocusable
import kotlin.math.max
import kotlin.math.min

private fun isTvDevice(): Boolean =
    sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv

val LocalSettingsPresentation = compositionLocalOf { false }

@Composable
fun SettingsPresentation(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettingsPresentation provides true, content = content)
}

object SettingsPresentationHelper {
    @Composable
    fun useMobile(): Boolean = LocalSettingsPresentation.current || !isTvDevice()

    @Composable
    fun accent(surface: Color): Color {
        val foreground = MaterialTheme.colorScheme.onSurface
        var color = AppColors.accent
        val bgLum = surface.luminance() + 0.05f
        for (step in 0 until 10) {
            val lum = color.luminance() + 0.05f
            val contrast = max(lum, bgLum) / min(lum, bgLum)
            if (contrast >= 4.5f) return color
            color = lerp(AppColors.accent, foreground, (step + 1) / 10f)
        }
        return foreground
    }

    @Composable
    fun cardColor(): Color {
        val scheme = MaterialTheme.colorScheme
        val bg = scheme.background
        if (bg.luminance() < 0.002f || bg == AppColors.defaultBg) {
            return Color(0xFF131319)
        }
        return scheme.onSurface.copy(alpha = 0.06f).compositeOver(bg)
    }

    @Composable
    fun sheetColor(): Color {
        val scheme = MaterialTheme.colorScheme
        val bg = scheme.background
        if (bg.luminance() < 0.002f || bg == AppColors.defaultBg) {
            return Color(0xFF15151C)
        }
        return scheme.onSurface.copy(alpha = 0.08f).compositeOver(bg)
    }

    @Composable
    fun borderColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)

    @Composable
    fun dividerColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)

    @Composable
    fun iconBadgeFill(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

    @Composable
    fun iconBadgeForeground(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f)

    @Composable
    fun subtitleColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)

    @Composable
    fun chevronColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
}

/** Alias object matching the helper calls from `SettingsSearchTarget`. */
object SettingsPresentationColorsCompat {
    @Composable
    fun accent(surface: Color): Color = SettingsPresentationHelper.accent(surface)

    @Composable
    fun cardColor(): Color = SettingsPresentationHelper.cardColor()
}

@Composable
fun SettingsAppBar(
    title: String,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    onBack: (() -> Unit)? = null,
    titleContent: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (isTvDevice()) {
            TvBackHeader(
                title = title,
                onBack = onBack,
                titleContent = titleContent,
                trailing = actions,
                modifier = Modifier.background(AppColors.bg),
            )
        } else {
            FloatingGlassHeaderBar(
                title = if (titleContent == null) title else null,
                titleContent = titleContent,
                showBack = showBack,
                onBack = onBack,
                actions = actions,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)
    }
}

@Composable
fun SettingsTile(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    semanticLabel: String? = null,
    subtitleMaxLines: Int? = 1,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    destructive: Boolean = false,
    iconAccent: Boolean = false,
    autofocus: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    searchId: String? = null,
    valueText: String? = null,
) {
    val isTv = isTvDevice()
    SettingsSearchReveal(
        title = title,
        id = searchId,
        focus = isTv && onClick != null,
    ) { focusRequester ->
        if (isTv && onClick != null) {
            TvListFocusable(
                autofocus = autofocus,
                focusRequester = focusRequester ?: androidx.compose.runtime.remember {
                    androidx.compose.ui.focus.FocusRequester()
                },
                semanticLabel = semanticLabel ?: title,
                onTap = onClick,
                modifier = modifier,
            ) {
                SettingsTileRow(
                    icon = icon,
                    title = title,
                    subtitle = subtitle,
                    subtitleMaxLines = subtitleMaxLines,
                    trailing = trailing,
                    onClick = null,
                    showChevron = true,
                    destructive = destructive,
                    iconAccent = iconAccent,
                    leading = leading,
                    valueText = valueText,
                )
            }
        } else {
            SettingsTileRow(
                icon = icon,
                title = title,
                subtitle = subtitle,
                subtitleMaxLines = subtitleMaxLines,
                trailing = trailing,
                onClick = onClick,
                showChevron = onClick != null,
                destructive = destructive,
                iconAccent = iconAccent,
                leading = leading,
                valueText = valueText,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun SettingsTileRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    subtitleMaxLines: Int?,
    trailing: (@Composable () -> Unit)?,
    onClick: (() -> Unit)?,
    showChevron: Boolean,
    destructive: Boolean,
    iconAccent: Boolean,
    leading: (@Composable () -> Unit)?,
    valueText: String?,
    modifier: Modifier = Modifier,
) {
    val mobile = SettingsPresentationHelper.useMobile()
    val scheme = MaterialTheme.colorScheme
    val cardSurface = if (mobile) SettingsPresentationHelper.cardColor() else AppColors.settingsCard
    val accent = if (mobile) SettingsPresentationHelper.accent(cardSurface) else AppColors.accent
    val primary = if (mobile) scheme.onSurface else AppColors.textPrimary
    val secondary = if (mobile) SettingsPresentationHelper.subtitleColor() else AppColors.textSecondary
    val chevronColor = if (mobile) SettingsPresentationHelper.chevronColor() else AppColors.textTertiary
    val fg = if (destructive) (if (mobile) scheme.error else accent) else null
    val accented = destructive || iconAccent
    val accentTint = if (destructive && mobile) scheme.error else accent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .let { mod ->
                if (onClick != null) mod.clickable(role = Role.Button, onClick = onClick) else mod
            }
            .padding(
                horizontal = if (mobile) 16.dp else 15.dp,
                vertical = if (mobile) 13.dp else 12.dp,
            )
            .testTag("settings_tile_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        } else {
            val boxSize = if (mobile) 40.dp else 34.dp
            val boxRadius = if (mobile) 12.dp else 10.dp
            val bg = when {
                accented -> accentTint.copy(alpha = if (mobile) 0.15f else 0.14f)
                mobile -> SettingsPresentationHelper.iconBadgeFill()
                else -> Color.White.copy(alpha = 0.08f)
            }
            val tint = when {
                accented -> accentTint
                mobile -> SettingsPresentationHelper.iconBadgeForeground()
                else -> secondary
            }
            Box(
                modifier = Modifier
                    .size(boxSize)
                    .clip(RoundedCornerShape(boxRadius))
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(if (mobile) 20.dp else 19.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.headline.copy(
                    color = fg ?: primary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.5.sp,
                ),
                maxLines = if (mobile) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = (if (mobile) AppText.body else AppText.caption).copy(
                        color = secondary,
                        fontSize = if (mobile) 13.sp else 12.8.sp,
                        fontWeight = if (mobile) FontWeight.Normal else FontWeight.Medium,
                        lineHeight = (if (mobile) 13f else 12.8f).times(1.3f).sp,
                    ),
                    maxLines = subtitleMaxLines ?: Int.MAX_VALUE,
                    overflow = if (subtitleMaxLines == null) TextOverflow.Clip else TextOverflow.Ellipsis,
                )
            }
            if (mobile && valueText != null) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = valueText,
                    style = AppText.body.copy(
                        color = secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(12.dp))
            trailing()
        } else if (showChevron) {
            Spacer(modifier = Modifier.width(12.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = chevronColor,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun SettingsCard(
    modifier: Modifier = Modifier,
    margin: PaddingValues? = null,
    radius: Dp = 16.dp,
    children: List<@Composable () -> Unit>,
) {
    val isTv = isTvDevice()
    val mobile = SettingsPresentationHelper.useMobile()
    val effectiveMargin = margin ?: if (isTv) {
        PaddingValues(start = 28.dp, end = 20.dp)
    } else {
        PaddingValues(horizontal = 16.dp)
    }
    val shape = RoundedCornerShape(if (mobile) 22.dp else radius)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(effectiveMargin),
        color = if (mobile) SettingsPresentationHelper.cardColor() else AppColors.settingsCard,
        shape = shape,
        border = if (mobile) {
            androidx.compose.foundation.BorderStroke(1.dp, SettingsPresentationHelper.borderColor())
        } else {
            null
        },
    ) {
        Column(
            modifier = if (isTv) Modifier.padding(vertical = 4.dp) else Modifier,
        ) {
            children.forEachIndexed { index, row ->
                if (index > 0) {
                    SettingsRowDivider()
                }
                row()
            }
        }
    }
}

@Composable
fun SettingsRowDivider(
    startIndent: Dp? = null,
    endIndent: Dp? = null,
) {
    val mobile = SettingsPresentationHelper.useMobile()
    HorizontalDivider(
        modifier = Modifier.padding(
            start = startIndent ?: if (mobile) 70.dp else 63.dp,
            end = endIndent ?: if (mobile) 16.dp else 0.dp,
        ),
        thickness = 1.dp,
        color = if (mobile) SettingsPresentationHelper.dividerColor() else AppColors.hairline,
    )
}

@Composable
fun SettingsSectionLabel(
    label: String,
    modifier: Modifier = Modifier,
    first: Boolean = false,
    muted: Boolean = false,
    searchId: String? = null,
) {
    val mobile = SettingsPresentationHelper.useMobile()
    val scheme = MaterialTheme.colorScheme
    SettingsSearchReveal(title = label, id = searchId) { _ ->
        if (!mobile) {
            Text(
                text = label.uppercase(),
                style = AppText.overline.copy(
                    fontSize = 12.sp,
                    letterSpacing = 0.6.sp,
                    color = if (muted) AppColors.textTertiary else AppColors.accent,
                ),
                modifier = modifier
                    .padding(
                        start = 28.dp,
                        top = if (first) 4.dp else 22.dp,
                        end = 22.dp,
                        bottom = 9.dp,
                    )
                    .semantics { heading() },
            )
        } else {
            val accent = SettingsPresentationHelper.accent(scheme.background)
            Row(
                modifier = modifier
                    .padding(
                        start = 20.dp,
                        top = if (first) 8.dp else 22.dp,
                        end = 20.dp,
                        bottom = 10.dp,
                    )
                    .semantics { heading() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 3.5.dp, height = 16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = label,
                    style = AppText.headline.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.1).sp,
                        color = scheme.onSurface,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
