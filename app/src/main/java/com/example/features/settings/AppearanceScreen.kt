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

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.theme.AppColors
import com.example.core.theme.AppFontPrefs
import com.example.core.theme.AppText
import com.example.core.theme.ThemeController
import com.example.core.ui.AnimationPrefs
import com.example.core.ui.BarMode
import com.example.core.ui.GlassPrefs
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsPresentationHelper
import com.example.core.ui.SettingsSearchReveal
import com.example.core.ui.SettingsSectionLabel
import com.example.core.ui.SettingsTile
import kotlinx.coroutines.launch

/** Values and setters whose core signatures the screen does not have yet. */
interface AppearancePrefsBinding {
    /** Must persist to the active viewer profile and apply the theme. */
    suspend fun updateProfileTheme(
        accentColor: Int? = null,
        materialYou: Boolean? = null,
        amoled: Boolean? = null,
    )
    suspend fun setListAnimations(value: Boolean)
    /** "rise", "fade" or "zoom". */
    val animStyle: String
    suspend fun setAnimStyle(style: String)
    val fadeListRemovals: Boolean
    suspend fun setFadeListRemovals(value: Boolean)
    suspend fun setGlass(value: Boolean)
    suspend fun setBarMode(mode: BarMode)
    val reverseEpisodes: Boolean
    suspend fun setReverseEpisodes(value: Boolean)
}

private enum class Picker { NONE, ACCENT, BACKGROUND, FONT, ANIM_STYLE, REMOVAL, BAR_MODE }

@Composable
fun AppearanceScreen(
    prefs: AppearancePrefsBinding,
    interfaceOptions: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    if (interfaceOptions) {
        Column { AppearanceOptions(prefs, interfaceOptions = true) }
        return
    }
    SettingsScaffold(
        title = stringResource(
            if (useMobileSettings) R.string.settings_appearance else R.string.theme_and_colour,
        ),
        backgroundColor = AppColors.bg,
        onBack = onBack,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(top = 4.dp, bottom = 32.dp),
        ) {
            AppearanceOptions(prefs, interfaceOptions = false)
        }
    }
}

@Composable
private fun AppearanceOptions(prefs: AppearancePrefsBinding, interfaceOptions: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mobile = useMobileSettings
    // Theme, font and prefs are plain values: these reads trigger recomposition.
    val themeRevision by ThemeController.revision.collectAsState()
    val fontRevision by AppFontPrefs.revision.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE")
    val version = themeRevision + fontRevision + tick
    var picker by remember { mutableStateOf(Picker.NONE) }
    val wallpaperSupported = remember { ThemeController.supported(context) }
    val materialYou = ThemeController.materialYou
    val amoled = ThemeController.amoled
    val adaptive = ThemeController.adaptiveColour
    val titleLogo = ThemeController.titleLogo
    val accentArgb = AppColors.accent.toArgb()
    val accentIsCustom = ThemeController.accentPresets.none { it.second.toArgb() == accentArgb }
    val listAnimations = AnimationPrefs.listAnimations
    val materialYouToast = stringResource(R.string.turn_off_material_you_to_pick_a_colour_yourself)
    val amoledToast = stringResource(R.string.turn_off_pure_black_first)
    val fontFailedToast = stringResource(R.string.font_download_failed)

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun save(block: suspend () -> Unit) {
        scope.launch {
            block()
            tick++
        }
    }
    fun blockedByMaterialYou(): Boolean {
        if (!materialYou) return false
        toast(materialYouToast)
        return true
    }

    if (!interfaceOptions) {
        SettingsSectionLabel(
            label = stringResource(R.string.accent_colour),
            first = true,
            searchId = "accentColour",
        )
        Blurb(stringResource(R.string.accent_colour_blurb))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
                // Dimmed while the wallpaper is choosing.
                .alpha(if (materialYou) 0.4f else 1f)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ThemeController.accentPresets.forEach { (name, color) ->
                AccentCard(
                    name = name,
                    color = color,
                    selected = !accentIsCustom && color.toArgb() == accentArgb,
                    isDefault = ThemeController.isDefault(color),
                    onClick = {
                        if (!blockedByMaterialYou()) {
                            save { prefs.updateProfileTheme(accentColor = color.toArgb()) }
                        }
                    },
                )
            }
            SettingsSearchReveal(
                title = stringResource(R.string.custom_colour),
                id = "customColour",
            ) { _ ->
                CustomCard(
                    selected = accentIsCustom,
                    currentColor = AppColors.accent,
                    onClick = { if (!blockedByMaterialYou()) picker = Picker.ACCENT },
                )
            }
        }
        SettingsSectionLabel(label = stringResource(R.string.theme))
        SettingsCard(
            children = buildList<@Composable () -> Unit> {
                if (wallpaperSupported) {
                    add {
                        SwitchTile(
                            icon = Icons.Outlined.Palette,
                            searchId = "materialYou",
                            title = stringResource(R.string.material_you),
                            subtitle = stringResource(R.string.colours_from_your_wallpaper),
                            value = materialYou,
                            onChanged = { save { prefs.updateProfileTheme(materialYou = it) } },
                        )
                    }
                }
                add {
                    SwitchTile(
                        icon = Icons.Outlined.DarkMode,
                        searchId = "pureBlackBackground",
                        title = stringResource(R.string.pure_black_background),
                        subtitle = stringResource(R.string.true_black_for_oled),
                        value = amoled,
                        onChanged = { save { prefs.updateProfileTheme(amoled = it) } },
                    )
                }
                add {
                    SettingsTile(
                        icon = Icons.Rounded.FormatColorFill,
                        searchId = "settingsBackgroundColour",
                        title = stringResource(
                            if (mobile) R.string.settings_background_colour
                            else R.string.background_colour,
                        ),
                        subtitle = stringResource(R.string.background_colour_desc),
                        subtitleMaxLines = null,
                        trailing = {
                            val shape = RoundedCornerShape(6.dp)
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .background(AppColors.bg, shape)
                                    .border(
                                        1.dp,
                                        if (mobile) {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                                        } else {
                                            AppColors.hairline
                                        },
                                        shape,
                                    ),
                            )
                        },
                        onClick = {
                            if (!blockedByMaterialYou()) {
                                if (amoled) toast(amoledToast) else picker = Picker.BACKGROUND
                            }
                        },
                    )
                }
                add {
                    SwitchTile(
                        icon = Icons.Outlined.AutoAwesome,
                        searchId = "settingsAdaptiveColour",
                        title = stringResource(
                            if (mobile) R.string.settings_adaptive_colour
                            else R.string.adaptive_colour,
                        ),
                        subtitle = stringResource(R.string.adaptive_colour_desc),
                        subtitleMaxLines = null,
                        value = adaptive,
                        onChanged = { save { ThemeController.setAdaptiveColour(it) } },
                    )
                }
                if (!mobile) {
                    add {
                        SwitchTile(
                            icon = Icons.Rounded.Title,
                            title = stringResource(R.string.title_artwork),
                            subtitle = stringResource(R.string.title_artwork_desc),
                            subtitleMaxLines = null,
                            value = titleLogo,
                            onChanged = { save { ThemeController.setTitleLogo(it) } },
                        )
                    }
                }
            },
        )
    }

    if (!mobile || interfaceOptions) {
        SettingsSectionLabel(label = stringResource(R.string.font))
        SettingsCard(
            children = buildList<@Composable () -> Unit> {
                if (mobile) {
                    add {
                        SwitchTile(
                            icon = Icons.Rounded.Title,
                            searchId = "titleArtwork",
                            title = stringResource(R.string.settings_title_artwork),
                            value = titleLogo,
                            onChanged = { save { ThemeController.setTitleLogo(it) } },
                        )
                    }
                }
                val fontLabel = AppFontPrefs.label
                add {
                    SettingsTile(
                        icon = Icons.Rounded.TextFields,
                        searchId = "appFont",
                        title = stringResource(
                            if (mobile) R.string.settings_app_font else R.string.app_font,
                        ),
                        subtitle = if (mobile) fontLabel else stringResource(R.string.app_font_desc),
                        trailing = if (mobile) null else {
                            { Text(fontLabel, style = AppText.caption) }
                        },
                        onClick = { picker = Picker.FONT },
                    )
                }
            },
        )

        SettingsSectionLabel(label = stringResource(R.string.display))
        val animStyle = prefs.animStyle
        val fadeRemovals = prefs.fadeListRemovals
        val glass = GlassPrefs.glass
        val barMode = GlassPrefs.barMode
        SettingsCard(
            children = buildList<@Composable () -> Unit> {
                add {
                    SwitchTile(
                        icon = Icons.Outlined.AutoAwesomeMotion,
                        searchId = "listAnimations",
                        title = stringResource(R.string.animate_lists),
                        subtitle = stringResource(R.string.cards_fade_in_as_you_scroll),
                        value = listAnimations,
                        onChanged = { save { prefs.setListAnimations(it) } },
                    )
                }
                // Only meaningful while the animation is on.
                if (listAnimations) {
                    add {
                        val style = animStyles().firstOrNull { it.value == animStyle }
                            ?: animStyles().first()
                        SettingsTile(
                            icon = Icons.Outlined.Animation,
                            searchId = "animationStyle",
                            title = stringResource(R.string.animation_style),
                            subtitle = style.subtitle,
                            trailing = {
                                Text(
                                    style.title,
                                    style = if (mobile) {
                                        AppText.caption.copy(
                                            color = SettingsPresentationHelper.subtitleColor(),
                                        )
                                    } else {
                                        AppText.caption
                                    },
                                )
                            },
                            onClick = { picker = Picker.ANIM_STYLE },
                        )
                    }
                }
                add {
                    SettingsTile(
                        icon = Icons.Outlined.Animation,
                        searchId = "listRemovalAnimation",
                        title = stringResource(R.string.list_removal_animation),
                        subtitle = stringResource(
                            if (fadeRemovals) R.string.anim_fade else R.string.anim_disintegrate,
                        ),
                        onClick = { picker = Picker.REMOVAL },
                    )
                }
                // Top bars and buttons only; the navbar has its own style setting.
                if (mobile) {
                    add {
                        SwitchTile(
                            icon = Icons.Rounded.BlurOn,
                            searchId = "glassBars",
                            title = stringResource(R.string.liquid_glass),
                            subtitle = stringResource(R.string.liquid_glass_desc),
                            value = glass,
                            onChanged = { save { prefs.setGlass(it) } },
                        )
                    }
                    add {
                        SettingsTile(
                            icon = Icons.Rounded.VerticalAlignTop,
                            searchId = "floatingBar",
                            title = stringResource(R.string.app_bar),
                            subtitle = barModeBlurb(barMode),
                            trailing = {
                                Text(
                                    barModeName(barMode),
                                    style = AppText.caption.copy(
                                        color = SettingsPresentationHelper.subtitleColor(),
                                    ),
                                )
                            },
                            onClick = { picker = Picker.BAR_MODE },
                        )
                    }
                }
            },
        )

        SettingsSectionLabel(
            label = stringResource(if (mobile) R.string.display else R.string.behaviour),
        )
        val reverse = prefs.reverseEpisodes
        SettingsCard(
            children = listOf<@Composable () -> Unit>(
                {
                    SwitchTile(
                        icon = Icons.Rounded.SwapVert,
                        searchId = "reverseEpisodes",
                        title = stringResource(
                            if (mobile) R.string.settings_reverse_episodes
                            else R.string.reverse_episodes_always,
                        ),
                        subtitle = stringResource(R.string.reverse_episodes_desc),
                        subtitleMaxLines = null,
                        value = reverse,
                        onChanged = { save { prefs.setReverseEpisodes(it) } },
                    )
                },
            ),
        )
    }

    val dismiss = { picker = Picker.NONE }
    when (picker) {
        Picker.NONE -> Unit
        Picker.ACCENT -> AccentColourDialog(
            initial = AppColors.accent,
            onDismiss = dismiss,
            onApply = {
                dismiss()
                save { prefs.updateProfileTheme(accentColor = it.toArgb()) }
            },
        )
        Picker.BACKGROUND -> BackgroundColourDialog(
            onDismiss = dismiss,
            onPicked = { colour: Color ->
                dismiss()
                save { ThemeController.setBackgroundColour(colour) }
            },
        )
        Picker.FONT -> FontSheet(
            onDismiss = dismiss,
            onPicked = { family ->
                if (family != AppFontPrefs.family) {
                    // Fetch before saving, or the platform default gets drawn.
                    scope.launch {
                        if (!AppFontPrefs.isBundled(family) && !AppFontPrefs.ensure(family)) {
                            toast(fontFailedToast)
                        } else {
                            AppFontPrefs.setFamily(family)
                            tick++
                        }
                    }
                }
            },
        )
        Picker.ANIM_STYLE -> SettingsOptionSheet(
            title = stringResource(R.string.animation_style),
            options = animStyles(),
            current = prefs.animStyle,
            onSelected = { save { prefs.setAnimStyle(it) } },
            onDismiss = dismiss,
        )
        Picker.REMOVAL -> SettingsOptionSheet(
            title = stringResource(R.string.list_removal_animation),
            options = listOf(
                SettingsSheetOption(false, stringResource(R.string.anim_disintegrate)),
                SettingsSheetOption(true, stringResource(R.string.anim_fade)),
            ),
            current = prefs.fadeListRemovals,
            onSelected = { save { prefs.setFadeListRemovals(it) } },
            onDismiss = dismiss,
        )
        Picker.BAR_MODE -> SettingsOptionSheet(
            title = stringResource(R.string.app_bar),
            options = listOf(BarMode.FLOATING, BarMode.PINNED, BarMode.STICKY).map {
                SettingsSheetOption(it, barModeName(it), barModeBlurb(it))
            },
            current = GlassPrefs.barMode,
            onSelected = { save { prefs.setBarMode(it) } },
            onDismiss = dismiss,
        )
    }
}

@Composable
private fun animStyles(): List<SettingsSheetOption<String>> = listOf(
    SettingsSheetOption(
        "rise", stringResource(R.string.anim_rise), stringResource(R.string.anim_rise_desc),
    ),
    SettingsSheetOption(
        "fade", stringResource(R.string.anim_fade), stringResource(R.string.anim_fade_desc),
    ),
    SettingsSheetOption(
        "zoom", stringResource(R.string.anim_zoom), stringResource(R.string.anim_zoom_desc),
    ),
)

@Composable
private fun barModeName(mode: BarMode): String = stringResource(
    when (mode) {
        BarMode.FLOATING -> R.string.bar_floating
        BarMode.PINNED -> R.string.bar_pinned
        BarMode.STICKY -> R.string.bar_sticky
    },
)

@Composable
private fun barModeBlurb(mode: BarMode): String = stringResource(
    when (mode) {
        BarMode.FLOATING -> R.string.bar_floating_desc
        BarMode.PINNED -> R.string.bar_pinned_desc
        BarMode.STICKY -> R.string.bar_sticky_desc
    },
)

/** Section description under a section label, indented to match it. */
@Composable
private fun Blurb(text: String) {
    val mobile = useMobileSettings
    Text(
        text,
        style = AppText.body.copy(
            fontSize = 13.sp,
            color = if (mobile) SettingsPresentationHelper.subtitleColor()
            else AppColors.textTertiary,
        ),
        modifier = Modifier.padding(
            start = if (mobile) 20.dp else 28.dp,
            end = if (mobile) 20.dp else 22.dp,
            bottom = 10.dp,
        ),
    )
}

/** A SettingsTile with a switch; the whole row toggles. */
@Composable
private fun SwitchTile(
    icon: ImageVector,
    title: String,
    value: Boolean,
    onChanged: (Boolean) -> Unit,
    searchId: String? = null,
    subtitle: String? = null,
    subtitleMaxLines: Int? = 1,
) {
    val mobile = useMobileSettings
    SettingsTile(
        icon = icon,
        title = title,
        searchId = searchId,
        subtitle = subtitle,
        subtitleMaxLines = subtitleMaxLines,
        onClick = { onChanged(!value) },
        trailing = {
            Switch(
                checked = value,
                // On TV the row is the only D-pad stop.
                onCheckedChange = if (mobile) onChanged else null,
                colors = if (mobile) {
                    SettingsControlDefaults.switchColors()
                } else {
                    SwitchDefaults.colors(
                        checkedThumbColor = AppColors.accent,
                        checkedTrackColor = AppColors.accent.copy(alpha = 0.5f),
                    )
                },
            )
        },
    )
}
