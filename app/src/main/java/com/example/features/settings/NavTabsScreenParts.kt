/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/settings/nav_tabs_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 */
package com.example.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SettingsPresentationHelper
import com.example.core.ui.liquidNavGlassSettings
import kotlin.math.roundToInt

/** A live miniature of the bar, redrawn as you edit. */
@Composable
internal fun NavPreview(binding: NavTabsBinding, state: NavSnapshot) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(104.dp)
            .background(SettingsPresentationHelper.cardColor(), shape)
            .border(1.dp, SettingsPresentationHelper.borderColor(), shape)
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (state.liquidStyle) LiquidPreview(binding, state) else DockPreview(binding, state)
    }
}

@Composable
private fun DockPreview(binding: NavTabsBinding, state: NavSnapshot) {
    val shape = RoundedCornerShape(20.dp)
    val half = state.tabs.size / 2
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.surface.copy(alpha = 0.55f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.07f), shape)
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.tabs.take(half).forEach { PreviewItem(binding, it, it == state.startTab) }
        if (binding.hasSwitcher) {
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(26.dp)
                    .background(AppColors.accent, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    binding.switcherIcon(),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        state.tabs.drop(half).forEach { PreviewItem(binding, it, it == state.startTab) }
    }
}

@Composable
private fun RowScope.PreviewItem(binding: NavTabsBinding, tab: String, active: Boolean) {
    val color = if (active) AppColors.accent else AppColors.textSecondary
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(19.dp), contentAlignment = Alignment.Center) {
            binding.TabIcon(tab, filled = active, tint = color, size = 18.dp)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            binding.tabLabel(tab),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 8.sp,
            letterSpacing = 0.1.sp,
            color = color,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/** Uses the real glass colour; refraction and blur are not reproduced. */
@Composable
private fun LiquidPreview(binding: NavTabsBinding, state: NavSnapshot) {
    val glass = liquidNavGlassSettings(
        tint = state.glassTint,
        extraBlur = state.glassBlurEnabled,
        glassVisibility = state.glassVisibility,
    )
    val edge = Color.White.copy(alpha = 0.16f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .height(48.dp)
                .background(glass.glassColor, CircleShape)
                .border(0.5.dp, edge, CircleShape)
                .padding(4.dp),
        ) {
            state.tabs.forEach { tab ->
                val active = tab == state.startTab
                val iconColor = if (active) AppColors.accent else AppColors.textPrimary
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            if (active) AppColors.accent.copy(alpha = 0.14f) else Color.Transparent,
                            CircleShape,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    binding.TabIcon(tab, filled = active, tint = iconColor, size = 16.dp)
                    Text(
                        binding.tabLabel(tab),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 8.sp,
                        color = if (active) AppColors.textPrimary else AppColors.textSecondary,
                    )
                }
            }
        }
        if (binding.hasSwitcher) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .size(42.dp)
                    .background(glass.glassColor, CircleShape)
                    .border(0.5.dp, edge, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Menu,
                    contentDescription = stringResource(R.string.change_content_mode),
                    tint = AppColors.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun headline() = AppText.headline.copy(
    color = MaterialTheme.colorScheme.onSurface,
    fontSize = 15.5.sp,
    fontWeight = FontWeight.SemiBold,
)

@Composable
private fun description() = AppText.body.copy(
    color = SettingsPresentationHelper.subtitleColor(),
    fontSize = 13.sp,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlassTintControl(
    value: Float,
    default: Float,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    onReset: () -> Unit,
) {
    val accent = SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
    val secondary = SettingsPresentationHelper.subtitleColor()
    val small = AppText.caption.copy(color = secondary, fontSize = 11.sp)
    val semanticsText = stringResource(R.string.black_tint_value, (value * 100).roundToInt())
    Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_glass_tint),
                style = headline(),
                modifier = Modifier.weight(1f),
            )
            if (value == default) {
                Text(
                    stringResource(R.string.default_label),
                    style = AppText.caption.copy(color = secondary),
                )
            } else {
                TextButton(onClick = onReset) { Text(stringResource(R.string.reset)) }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.glass_tint_desc), style = description())
        Spacer(Modifier.height(8.dp))
        // The track runs white to black in every language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(50.dp)) {
                val inset = 10.dp
                val defaultX = inset + (maxWidth - inset * 2) * default
                Text(
                    stringResource(R.string.default_label),
                    style = small.copy(fontSize = 9.sp),
                    modifier = Modifier.offset(
                        x = (defaultX - 20.dp)
                            .coerceIn(0.dp, (maxWidth - 40.dp).coerceAtLeast(0.dp)),
                    ),
                )
                Box(
                    Modifier
                        .offset(x = defaultX - 1.dp, y = 22.dp)
                        .size(2.dp, 16.dp)
                        .background(secondary, CircleShape),
                )
                Slider(
                    value = value,
                    onValueChange = onChange,
                    onValueChangeFinished = onDone,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .height(40.dp)
                        .semantics { stateDescription = semanticsText },
                    thumb = { Box(Modifier.size(20.dp).background(accent, CircleShape)) },
                    track = { _ ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(
                                    Brush.horizontalGradient(listOf(Color.White, Color.Black)),
                                    CircleShape,
                                ),
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tint_white), style = small)
            Text(stringResource(R.string.tint_black), style = small)
        }
    }
}

@Composable
internal fun GlassVisibilityControl(
    value: Float,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    val accent = SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
    Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_nav_visibility),
                style = headline(),
                modifier = Modifier.weight(1f),
            )
            Text(
                if (value == 0f) stringResource(R.string.off_default)
                else stringResource(R.string.percent_value, (value * 100).roundToInt()),
                style = AppText.caption.copy(color = accent, fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .background(accent.copy(alpha = 0.15f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.glass_visibility_desc), style = description())
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onDone,
            steps = 19,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor =
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
            ),
        )
    }
}

@Composable
private fun TabBadge(background: Color, content: @Composable () -> Unit) {
    Box(
        Modifier.size(40.dp).background(background, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The tabs on the bar, reordered by dragging the handle. */
@Composable
internal fun ReorderableTabs(
    binding: NavTabsBinding,
    tabs: List<String>,
    canRemove: Boolean,
    onReorder: (List<String>) -> Unit,
    onDrop: () -> Unit,
    onRemove: (String) -> Unit,
) {
    val currentTabs by rememberUpdatedState(tabs)
    val reorder by rememberUpdatedState(onReorder)
    val drop by rememberUpdatedState(onDrop)
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(0) }

    fun finish() {
        dragging = null
        offset = 0f
        drop()
    }

    Column {
        tabs.forEach { tab ->
            key(tab) {
                val handle = Modifier.pointerInput(tab) {
                    detectDragGestures(
                        onDragStart = { dragging = tab },
                        onDragEnd = { finish() },
                        onDragCancel = { finish() },
                    ) { change, amount ->
                        change.consume()
                        offset += amount.y
                        val from = currentTabs.indexOf(tab)
                        val to = when {
                            rowHeight == 0 -> from
                            offset > rowHeight / 2f -> from + 1
                            offset < -rowHeight / 2f -> from - 1
                            else -> from
                        }
                        if (to != from && to in currentTabs.indices) {
                            reorder(
                                currentTabs.toMutableList().apply { add(to, removeAt(from)) },
                            )
                            offset -= (to - from) * rowHeight
                        }
                    }
                }
                Box(
                    Modifier
                        .onSizeChanged { rowHeight = it.height }
                        .zIndex(if (dragging == tab) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging == tab) offset else 0f },
                ) {
                    TabRow(
                        binding = binding,
                        tab = tab,
                        onBar = true,
                        enabled = canRemove,
                        handle = handle,
                    ) { onRemove(tab) }
                }
            }
        }
    }
}

@Composable
internal fun TabRow(
    binding: NavTabsBinding,
    tab: String,
    onBar: Boolean,
    enabled: Boolean,
    handle: Modifier = Modifier,
    onAction: () -> Unit,
) {
    val secondary = SettingsPresentationHelper.subtitleColor()
    val chevron = SettingsPresentationHelper.chevronColor()
    val tint = if (onBar) SettingsPresentationHelper.iconBadgeForeground() else secondary
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBar) {
            Box(handle.size(width = 29.dp, height = 40.dp), Alignment.CenterStart) {
                Icon(
                    Icons.Rounded.DragIndicator,
                    contentDescription = null,
                    tint = chevron,
                    modifier = Modifier.size(19.dp),
                )
            }
        } else {
            Spacer(Modifier.width(29.dp))
        }
        TabBadge(SettingsPresentationHelper.iconBadgeFill()) {
            binding.TabIcon(tab, filled = false, tint = tint, size = 20.dp)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            binding.tabLabel(tab),
            style = if (onBar) headline() else headline().copy(color = secondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (binding.isPinned(tab)) {
            PinnedLabel()
        } else {
            val accent =
                SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
            val label = when {
                onBar && enabled -> stringResource(R.string.nav_tabs_remove)
                onBar -> stringResource(R.string.nav_tabs_keep_min_tabs, binding.minTabs)
                enabled -> stringResource(R.string.nav_tabs_add)
                else -> stringResource(R.string.nav_tabs_bar_full)
            }
            IconButton(onClick = onAction, enabled = enabled, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (onBar) Icons.Rounded.RemoveCircleOutline else Icons.Rounded.AddCircleOutline,
                    contentDescription = label,
                    tint = when {
                        !enabled -> chevron.copy(alpha = 0.45f)
                        onBar -> secondary
                        else -> accent
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun PinnedLabel() {
    Text(
        stringResource(R.string.pinned),
        style = AppText.caption.copy(
            color = SettingsPresentationHelper.chevronColor(),
            fontSize = 12.sp,
        ),
        modifier = Modifier.padding(end = 8.dp),
    )
}

/** Listed but not editable: explains the extra icon in the preview. */
@Composable
internal fun SwitcherRow(binding: NavTabsBinding) {
    val accent = SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(28.dp))
        TabBadge(accent.copy(alpha = 0.15f)) {
            Icon(
                binding.switcherIcon(),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.nav_tabs_switcher), style = headline())
            Text(stringResource(R.string.nav_tabs_switcher_why), style = description())
        }
        PinnedLabel()
    }
}

@Composable
internal fun StartRow(
    binding: NavTabsBinding,
    tab: String,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    val accent = SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
    val tint = if (chosen) accent else SettingsPresentationHelper.iconBadgeForeground()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !chosen, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabBadge(
            if (chosen) accent.copy(alpha = 0.15f)
            else SettingsPresentationHelper.iconBadgeFill(),
        ) {
            binding.TabIcon(tab, filled = chosen, tint = tint, size = 20.dp)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            binding.tabLabel(tab),
            style = if (chosen) headline()
            else headline().copy(color = SettingsPresentationHelper.subtitleColor()),
            modifier = Modifier.weight(1f),
        )
        if (chosen) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
