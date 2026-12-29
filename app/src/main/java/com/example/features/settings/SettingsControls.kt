/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/settings_controls.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 * Note: Compose has no per-component theme, so switch/checkbox/segmented/
 * outlined-button colours come from SettingsControlDefaults explicitly.
 */
package com.example.features.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.AppText
import com.example.core.ui.SettingsPresentation
import com.example.core.ui.SettingsPresentationHelper
import kotlinx.coroutines.launch

private fun onAccentFor(accent: Color): Color =
    if (accent.luminance() > 0.179f) Color.Black else Color.White

/**
 * Applies the mobile control colors together so related enable, focus, and
 * selected states share a palette across Settings screens and modal sheets.
 */
@Composable
fun SettingsControls(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = SettingsPresentationHelper.accent(scheme.surface)
    MaterialTheme(
        colorScheme = scheme.copy(primary = accent, onPrimary = onAccentFor(accent)),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

/** Exact control states; use inside [SettingsControls]. */
object SettingsControlDefaults {
    val segmentedShape = RoundedCornerShape(14.dp)

    @Composable
    fun switchColors(): SwitchColors {
        val scheme = MaterialTheme.colorScheme
        val accent = scheme.primary
        val onAccent = scheme.onPrimary
        val on = scheme.onSurface
        return SwitchDefaults.colors(
            checkedThumbColor = onAccent,
            checkedTrackColor = accent,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = on.copy(alpha = 0.72f),
            uncheckedTrackColor = on.copy(alpha = 0.12f),
            uncheckedBorderColor = on.copy(alpha = 0.18f),
            disabledCheckedThumbColor = onAccent.copy(alpha = 0.65f),
            disabledCheckedTrackColor = accent.copy(alpha = 0.38f),
            disabledCheckedBorderColor = Color.Transparent,
            disabledUncheckedThumbColor = on.copy(alpha = 0.35f),
            disabledUncheckedTrackColor = on.copy(alpha = 0.12f),
            disabledUncheckedBorderColor = on.copy(alpha = 0.18f),
        )
    }

    @Composable
    fun checkboxColors(): CheckboxColors = CheckboxDefaults.colors(
        checkedColor = MaterialTheme.colorScheme.primary,
        uncheckedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
        checkmarkColor = MaterialTheme.colorScheme.onPrimary,
    )

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun segmentedColors(): SegmentedButtonColors {
        val accent = MaterialTheme.colorScheme.primary
        val on = MaterialTheme.colorScheme.onSurface
        return SegmentedButtonDefaults.colors(
            activeContainerColor = accent.copy(alpha = 0.16f),
            activeContentColor = accent,
            activeBorderColor = on.copy(alpha = 0.12f),
            inactiveContainerColor = Color.Transparent,
            inactiveContentColor = on.copy(alpha = 0.76f),
            inactiveBorderColor = on.copy(alpha = 0.12f),
        )
    }

    @Composable
    fun outlinedButtonColors(): ButtonColors = ButtonDefaults.outlinedButtonColors(
        contentColor = MaterialTheme.colorScheme.onSurface,
    )

    @Composable
    fun outlinedButtonBorder(): BorderStroke =
        BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
}

/** [step] and [divisions] mirror the Dart API; only [divisions] snaps the track. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSlider(
    title: String,
    value: Double,
    min: Double,
    max: Double,
    format: (Double) -> String,
    onChanged: ((Double) -> Unit)?,
    modifier: Modifier = Modifier,
    description: String? = null,
    step: Double? = null,
    trackDirection: LayoutDirection? = null,
    divisions: Int? = null,
    onChangeEnd: ((Double) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
    val secondary = SettingsPresentationHelper.subtitleColor()
    val enabled = onChanged != null
    var latest by remember { mutableDoubleStateOf(value) }
    SideEffect { latest = value }

    val fraction =
        if (max > min) ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f) else 0f

    Column(modifier.fillMaxWidth().padding(start = 16.dp, top = 11.dp, end = 16.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.headline.copy(
                    color = if (enabled) scheme.onSurface else secondary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                format(value),
                style = AppText.caption.copy(
                    color = if (enabled) accent else secondary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
        if (description != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                description,
                style = AppText.body.copy(
                    color = secondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = 17.sp,
                ),
            )
        }
        CompositionLocalProvider(
            LocalLayoutDirection provides (trackDirection ?: LocalLayoutDirection.current),
        ) {
            val dim = if (enabled) 1f else 0.38f
            Slider(
                value = value.toFloat(),
                onValueChange = {
                    latest = it.toDouble()
                    onChanged?.invoke(it.toDouble())
                },
                onValueChangeFinished = { onChangeEnd?.invoke(latest) },
                enabled = enabled,
                valueRange = min.toFloat()..max.toFloat(),
                steps = divisions?.let { (it - 1).coerceAtLeast(0) } ?: 0,
                modifier = Modifier.semantics { stateDescription = format(value) },
                thumb = {
                    Box(Modifier.size(15.dp).background(accent.copy(alpha = dim), CircleShape))
                },
                track = { _ ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.5.dp)
                            .clip(CircleShape)
                            .background(scheme.onSurface.copy(alpha = 0.14f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .fillMaxHeight()
                                .background(accent.copy(alpha = dim), CircleShape),
                        )
                    }
                },
            )
        }
    }
}

@Composable
fun SettingsStatusBadge(label: String, modifier: Modifier = Modifier) {
    val accent = SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
    val maxWidth = (LocalConfiguration.current.screenWidthDp * 0.28f).dp
    Box(
        modifier
            .background(accent.copy(alpha = 0.15f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = AppText.caption.copy(color = accent, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.widthIn(max = maxWidth),
        )
    }
}

data class SettingsSheetOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null,
)

/** Shared modal bottom-sheet shell matching Settings card surfaces & dividers. */
@Composable
fun SettingsSheetSurface(
    title: String,
    subtitle: String? = null,
    body: @Composable () -> Unit,
) {
    SettingsPresentation {
        SettingsControls {
            val scheme = MaterialTheme.colorScheme
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SettingsPresentationHelper.sheetColor(),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                border = BorderStroke(1.dp, SettingsPresentationHelper.borderColor()),
            ) {
                Column(Modifier.navigationBarsPadding()) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 12.dp, bottom = 8.dp)
                            .size(36.dp, 4.dp)
                            .background(scheme.onSurface.copy(alpha = 0.22f), CircleShape),
                    )
                    Text(
                        title,
                        style = AppText.headline.copy(
                            color = scheme.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.padding(
                            start = 20.dp,
                            top = 4.dp,
                            end = 20.dp,
                            bottom = if (subtitle == null) 10.dp else 4.dp,
                        ),
                    )
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = AppText.body.copy(
                                color = SettingsPresentationHelper.subtitleColor(),
                                fontSize = 13.sp,
                            ),
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                        )
                    }
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = SettingsPresentationHelper.dividerColor(),
                    )
                    Box(Modifier.weight(1f, fill = false)) { body() }
                }
            }
        }
    }
}

/**
 * Themed option picker sheet. Show it while your "open" state is true;
 * clear that state in [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SettingsOptionSheet(
    title: String,
    options: List<SettingsSheetOption<T>>,
    current: T,
    onSelected: (T) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    maxHeightFraction: Float = 0.65f,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val maxHeight = (LocalConfiguration.current.screenHeightDp * maxHeightFraction).dp

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
    ) {
        SettingsSheetSurface(title = title, subtitle = subtitle) {
            val accent =
                SettingsPresentationHelper.accent(SettingsPresentationHelper.sheetColor())
            val divider = SettingsPresentationHelper.dividerColor()
            LazyColumn(
                modifier = Modifier.heightIn(max = maxHeight),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                itemsIndexed(options) { index, option ->
                    val selected = option.value == current
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            thickness = 1.dp,
                            color = divider,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelected(option.value)
                                scope.launch { sheetState.hide() }
                                    .invokeOnCompletion { onDismiss() }
                            }
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                option.title,
                                style = AppText.body.copy(
                                    color = if (selected) accent
                                    else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (selected) FontWeight.SemiBold
                                    else FontWeight.Normal,
                                    fontSize = 15.5.sp,
                                ),
                            )
                            option.subtitle?.let {
                                Text(
                                    it,
                                    style = AppText.body.copy(
                                        color = SettingsPresentationHelper.subtitleColor(),
                                        fontSize = 13.sp,
                                    ),
                                )
                            }
                        }
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
