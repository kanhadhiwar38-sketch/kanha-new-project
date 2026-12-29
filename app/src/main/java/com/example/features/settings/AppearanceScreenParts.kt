/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/appearance_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 */
package com.example.features.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.core.theme.AppColors
import com.example.core.theme.AppFontPrefs
import com.example.core.theme.AppText
import com.example.core.theme.ThemeController
import com.example.core.ui.SettingsPresentationHelper
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlinx.coroutines.launch

private val Rainbow = listOf(
    Color(0xFFFF4D57), Color(0xFFFFB020), Color(0xFF32D583), Color(0xFF3DD6D0),
    Color(0xFF4D8DFF), Color(0xFF9B6DFF), Color(0xFFFF5FA2), Color(0xFFFF4D57),
)

private val HueTrack = listOf(
    Color(0xFFF43F5E), Color(0xFFF59E0B), Color(0xFF84CC16), Color(0xFF10B981),
    Color(0xFF06B6D4), Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFEC4899),
    Color(0xFFF43F5E),
)

private fun Color.toHsv(): FloatArray =
    FloatArray(3).also { android.graphics.Color.colorToHSV(toArgb(), it) }

/** Frame shared by the preset cards and the custom card. */
@Composable
private fun PickerCard(
    label: String,
    selected: Boolean,
    selectedBorder: Color,
    onClick: () -> Unit,
    preview: @Composable BoxScope.() -> Unit,
) {
    val mobile = SettingsPresentationHelper.useMobile()
    val cardBg = if (mobile) SettingsPresentationHelper.cardColor() else AppColors.surface
    val border = if (mobile) SettingsPresentationHelper.borderColor() else AppColors.hairline
    val titleColor = if (mobile) MaterialTheme.colorScheme.onSurface else AppColors.textPrimary
    val muted = if (mobile) SettingsPresentationHelper.subtitleColor() else AppColors.textSecondary
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .width(98.dp)
            .clip(shape)
            .background(cardBg)
            .border(if (selected) 2.dp else 1.dp, if (selected) selectedBorder else border, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(58.dp), content = preview)
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = AppText.caption.copy(
                color = if (selected) titleColor else muted,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
        )
    }
}

/** A single accent option, rendered as a mini app preview in that colour. */
@Composable
internal fun AccentCard(
    name: String,
    color: Color,
    selected: Boolean,
    isDefault: Boolean,
    onClick: () -> Unit,
) {
    val mobile = SettingsPresentationHelper.useMobile()
    val cardBg = if (mobile) SettingsPresentationHelper.cardColor() else AppColors.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val innerBg = if (mobile) onSurface.copy(alpha = 0.07f) else AppColors.surface2
    val barMuted = if (mobile) onSurface.copy(alpha = 0.28f) else AppColors.textTertiary
    PickerCard(
        label = if (isDefault) stringResource(R.string.default_label) else name,
        selected = selected,
        selectedBorder = if (mobile) SettingsPresentationHelper.accent(cardBg) else color,
        onClick = onClick,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(innerBg, RoundedCornerShape(10.dp))
                .padding(9.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Box(Modifier.size(34.dp, 5.dp).background(barMuted, RoundedCornerShape(3.dp)))
            Row {
                Box(Modifier.size(40.dp, 13.dp).background(color, RoundedCornerShape(7.dp)))
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(13.dp).background(color.copy(alpha = 0.22f), CircleShape))
            }
            Box(
                Modifier
                    .size(58.dp, 4.dp)
                    .background(color.copy(alpha = 0.55f), RoundedCornerShape(3.dp)),
            )
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .background(color, CircleShape)
                    .border(2.dp, if (mobile) cardBg else AppColors.surface2, CircleShape)
                    .padding(4.dp),
            ) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = if (color.luminance() > 0.45f) Color.Black else Color.White,
                    modifier = Modifier.size(11.dp),
                )
            }
        }
    }
}

@Composable
internal fun CustomCard(selected: Boolean, currentColor: Color, onClick: () -> Unit) {
    val mobile = SettingsPresentationHelper.useMobile()
    val cardBg = if (mobile) SettingsPresentationHelper.cardColor() else AppColors.surface
    val iconColor = if (mobile) MaterialTheme.colorScheme.onSurface else AppColors.textPrimary
    PickerCard(
        label = stringResource(R.string.custom),
        selected = selected,
        selectedBorder = currentColor,
        onClick = onClick,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.sweepGradient(Rainbow), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.background(cardBg, CircleShape).padding(7.dp)) {
                Icon(
                    if (selected) Icons.Rounded.Check else Icons.Rounded.Colorize,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** Hue ring with a saturation/value square inside. */
@Composable
private fun HueWheel(hsv: FloatArray, onChange: (FloatArray) -> Unit) {
    val current by rememberUpdatedState(hsv)
    val change by rememberUpdatedState(onChange)
    Canvas(
        Modifier
            .size(240.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val centre = Offset(size.width / 2f, size.height / 2f)
                    val inner = size.width / 2f - 24.dp.toPx()
                    val side = inner * sqrt(2f) * 0.9f
                    val start = down.position - centre
                    val onRing = hypot(start.x, start.y) > inner

                    fun update(position: Offset) {
                        val p = position - centre
                        val next = current.copyOf()
                        if (onRing) {
                            val degrees = Math.toDegrees(atan2(p.y, p.x).toDouble()).toFloat()
                            next[0] = (degrees + 360f) % 360f
                        } else {
                            next[1] = (p.x / side + 0.5f).coerceIn(0f, 1f)
                            next[2] = (0.5f - p.y / side).coerceIn(0f, 1f)
                        }
                        change(next)
                    }
                    down.consume()
                    update(down.position)
                    drag(down.id) {
                        update(it.position)
                        it.consume()
                    }
                }
            },
    ) {
        val ring = 24.dp.toPx()
        val outer = size.width / 2f
        val inner = outer - ring
        val side = inner * sqrt(2f) * 0.9f
        val hueColours = List(7) { Color.hsv(it * 60f % 360f, 1f, 1f) }
        drawCircle(
            Brush.sweepGradient(hueColours),
            radius = outer - ring / 2,
            style = Stroke(ring),
        )
        val topLeft = Offset(center.x - side / 2, center.y - side / 2)
        val square = Size(side, side)
        drawRect(
            Brush.horizontalGradient(
                listOf(Color.White, Color.hsv(hsv[0], 1f, 1f)),
                startX = topLeft.x,
                endX = topLeft.x + side,
            ),
            topLeft,
            square,
        )
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Transparent, Color.Black),
                startY = topLeft.y,
                endY = topLeft.y + side,
            ),
            topLeft,
            square,
        )
        val radians = Math.toRadians(hsv[0].toDouble())
        val hueThumb = center + Offset(
            (kotlin.math.cos(radians) * (outer - ring / 2)).toFloat(),
            (kotlin.math.sin(radians) * (outer - ring / 2)).toFloat(),
        )
        val svThumb = topLeft + Offset(hsv[1] * side, (1f - hsv[2]) * side)
        listOf(hueThumb, svThumb).forEach {
            drawCircle(
                Color.White,
                radius = 9.dp.toPx(),
                center = it,
                style = Stroke(3.dp.toPx()),
            )
        }
    }
}

@Composable
internal fun AccentColourDialog(
    initial: Color,
    onDismiss: () -> Unit,
    onApply: (Color) -> Unit,
) {
    val mobile = useMobileSettings
    val sheetBg = if (mobile) SettingsPresentationHelper.sheetColor() else AppColors.surface
    val accent = if (mobile) SettingsPresentationHelper.accent(sheetBg) else AppColors.accent
    val muted = if (mobile) SettingsPresentationHelper.subtitleColor() else AppColors.textSecondary
    var hsv by remember { mutableStateOf(initial.toHsv()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = sheetBg,
        title = {
            Text(
                stringResource(R.string.custom_colour),
                style = AppText.headline.copy(
                    color = if (mobile) MaterialTheme.colorScheme.onSurface
                    else AppColors.textPrimary,
                ),
            )
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HueWheel(hsv) { hsv = it }
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .size(48.dp)
                        .background(Color.hsv(hsv[0], hsv[1], hsv[2]), CircleShape),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = muted)
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(Color.hsv(hsv[0], hsv[1], hsv[2])) }) {
                Text(stringResource(R.string.apply), color = accent)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackRow(
    label: String,
    valueLabel: String,
    gradient: List<Color>,
    value: Float,
    max: Float,
    onChange: (Float) -> Unit,
) {
    val mobile = useMobileSettings
    val onSheet = if (mobile) MaterialTheme.colorScheme.onSurface else Color(0xFFE9E9EF)
    val muted = if (mobile) SettingsPresentationHelper.subtitleColor() else AppColors.textSecondary
    val border = if (mobile) SettingsPresentationHelper.borderColor() else AppColors.hairline
    val shape = RoundedCornerShape(8.dp)
    Row {
        Text(
            label,
            style = AppText.body.copy(
                color = onSheet,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp,
            ),
        )
        Spacer(Modifier.weight(1f))
        Text(valueLabel, style = AppText.caption.copy(color = muted))
    }
    Spacer(Modifier.height(8.dp))
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = 0f..max,
        modifier = Modifier.height(34.dp),
        thumb = {
            Box(
                Modifier.size(22.dp).shadow(5.dp, CircleShape)
                    .background(Color.White, CircleShape),
            )
        },
        track = { _ ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .background(Brush.horizontalGradient(gradient), shape)
                    .border(1.dp, border, shape),
            )
        },
    )
    Spacer(Modifier.height(17.dp))
}

/** Sliders instead of the wheel, so brightness simply ends at the readable maximum. */
@Composable
internal fun BackgroundColourDialog(onDismiss: () -> Unit, onPicked: (Color) -> Unit) {
    // Maximum brightness, taken from what the controller darkens white to.
    val maxValue = remember { ThemeController.darkened(Color.White).toHsv()[2] }
    val start = remember { AppColors.bg.toHsv() }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var sat by remember { mutableFloatStateOf(start[1]) }
    var bright by remember { mutableFloatStateOf(start[2].coerceAtMost(maxValue)) }
    val colour = Color.hsv(hue.coerceIn(0f, 360f), sat, bright)
    val mobile = useMobileSettings
    val sheetBg = if (mobile) SettingsPresentationHelper.sheetColor() else AppColors.surface
    val onSheet = if (mobile) MaterialTheme.colorScheme.onSurface else Color(0xFFE9E9EF)
    val muted = if (mobile) SettingsPresentationHelper.subtitleColor() else AppColors.textSecondary
    val accent = if (mobile) SettingsPresentationHelper.accent(sheetBg) else AppColors.accent
    val border = if (mobile) SettingsPresentationHelper.borderColor() else AppColors.hairline
    val hueNames = listOf(
        R.string.hue_red, R.string.hue_orange, R.string.hue_yellow, R.string.hue_lime,
        R.string.hue_green, R.string.hue_teal, R.string.hue_cyan, R.string.hue_azure,
        R.string.hue_blue, R.string.hue_indigo, R.string.hue_violet, R.string.hue_magenta,
    )
    val hueName = stringResource(hueNames[((hue % 360f) / 30f).toInt() % 12])
    val satName = stringResource(
        when {
            sat < 0.15f -> R.string.sat_muted
            sat < 0.45f -> R.string.level_soft
            sat < 0.75f -> R.string.sat_rich
            else -> R.string.sat_full
        },
    )
    val brightName = stringResource(
        when {
            bright < 0.14f -> R.string.bright_dim
            bright < 0.28f -> R.string.level_soft
            bright < 0.4f -> R.string.bright_deep
            else -> R.string.bright_max
        },
    )
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = sheetBg,
            shape = RoundedCornerShape(26.dp),
            border = if (mobile) androidx.compose.foundation.BorderStroke(1.dp, border) else null,
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 12.dp),
            ) {
                Text(
                    stringResource(R.string.background_colour),
                    style = AppText.headline.copy(color = onSheet),
                )
                Spacer(Modifier.height(16.dp))
                val previewShape = RoundedCornerShape(18.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                        .clip(previewShape)
                        .background(colour)
                        .background(
                            Brush.linearGradient(
                                0f to Color.White.copy(alpha = 0.14f),
                                0.42f to Color.Transparent,
                            ),
                        )
                        .border(1.dp, border, previewShape),
                ) {
                    Text(
                        stringResource(R.string.colour_preview, hueName),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                            .background(Color.Black.copy(alpha = 0.4f), CircleShape)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
                TrackRow(stringResource(R.string.hue), hueName, HueTrack, hue, 360f) { hue = it }
                TrackRow(
                    stringResource(R.string.saturation),
                    satName,
                    listOf(
                        Color.hsv(hue.coerceIn(0f, 360f), 0f, bright),
                        Color.hsv(hue.coerceIn(0f, 360f), 1f, bright),
                    ),
                    sat,
                    1f,
                ) { sat = it }
                TrackRow(
                    stringResource(R.string.brightness),
                    brightName,
                    listOf(Color(0xFF050507), lerp(Color.Black, colour, 0.55f), colour),
                    bright,
                    maxValue,
                ) { bright = it }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onPicked(AppColors.defaultBg) }) {
                        Text(stringResource(R.string.reset), color = muted)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel), color = muted)
                    }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = { onPicked(colour) },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 11.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = if (accent.luminance() > 0.179f) Color.Black
                            else Color.White,
                        ),
                    ) {
                        Text(
                            stringResource(R.string.apply),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

/** Every bundled choice is previewed in its own face. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FontSheet(onDismiss: () -> Unit, onPicked: (String) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.65f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
    ) {
        SettingsSheetSurface(title = stringResource(R.string.app_font)) {
            val accent =
                SettingsPresentationHelper.accent(SettingsPresentationHelper.sheetColor())
            val secondary = SettingsPresentationHelper.subtitleColor()
            LazyColumn(
                modifier = Modifier.heightIn(max = maxHeight),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                items(AppFontPrefs.fonts) { font ->
                    val selected = font.family == AppFontPrefs.family
                    val face = if (font.bundled) AppText.resolveFontFamily(font.family) else null
                    val system = AppFontPrefs.isSystem(font.family)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onPicked(font.family)
                                scope.launch { sheetState.hide() }
                                    .invokeOnCompletion { onDismiss() }
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                font.label,
                                style = AppText.body.copy(
                                    fontFamily = face,
                                    color = if (selected) accent
                                    else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (selected) FontWeight.SemiBold
                                    else FontWeight.Normal,
                                    fontSize = 16.sp,
                                ),
                            )
                            Text(
                                stringResource(
                                    when {
                                        system -> R.string.font_system_desc
                                        font.bundled -> R.string.font_bundled_desc
                                        else -> R.string.font_download_desc
                                    },
                                ),
                                style = AppText.body.copy(
                                    fontFamily = face,
                                    color = secondary,
                                    fontSize = 13.sp,
                                ),
                            )
                        }
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = accent)
                        } else if (!font.bundled && !system) {
                            Icon(
                                Icons.Outlined.Download,
                                contentDescription = null,
                                tint = SettingsPresentationHelper.chevronColor(),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
