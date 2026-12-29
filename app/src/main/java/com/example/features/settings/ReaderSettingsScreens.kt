/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/reader_settings_screen.dart
 * (mobile pages: manga, novel)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-29), reviewed against core APIs.
 * Note: the Dart tap-zones editor and manga-translation sheets have no
 * Kotlin counterpart yet; translation values that live in ReaderPrefs are
 * exposed inline instead, and the tap-zones row is omitted.
 */
package com.example.features.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.FilterBAndW
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.FormatAlignJustify
import androidx.compose.material.icons.outlined.FormatIndentIncrease
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.FormatPaint
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.FormatTextdirectionRToL
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material.icons.outlined.ViewStream
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.playback.K_SUBTITLE_LANGUAGES
import com.example.core.reading.ReaderPrefs
import com.example.core.reading.manga_translation.MangaOnlineTranslationProvider
import com.example.core.reading.manga_translation.MangaTranslationEngine
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsSectionLabel

@Composable
private fun rememberReaderPrefs(): ReaderPrefs {
    val prefs = remember { sl.getOrNull<ReaderPrefs>() ?: ReaderPrefs() }
    // Recompose when any reader pref changes (sliders save on release).
    @Suppress("UNUSED_VARIABLE") val revision by prefs.revision.collectAsState()
    return prefs
}

// ── Manga reader ─────────────────────────────────────────────────────────────

@Composable
fun MangaReaderSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberReaderPrefs()

    SettingsPageColumn(title = l.settingsMangaReader, onBack = onBack) {
        SettingsSectionLabel(l.modeManga, first = true)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.SwapHoriz,
                    title = l.readingMode,
                    options = listOf(
                        "ltr" to "Left to right",
                        "rtl" to "Right to left",
                        "vertical" to "Vertical",
                    ),
                    current = prefs.direction,
                    onPicked = { prefs.setDirection(it) },
                    searchId = "readingMode",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.FitScreen,
                    title = l.fit,
                    options = listOf(
                        "contain" to "Contain", "width" to "Width", "height" to "Height",
                        "original" to "Original", "smart" to "Smart",
                    ),
                    current = prefs.fitMode,
                    onPicked = { prefs.setFitMode(it) },
                    searchId = "fit",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.AutoStories, l.paperPageTurn, prefs.paperPageTurn,
                    { prefs.setPaperPageTurn(it) }, searchId = "paperPageTurn",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FormatListNumbered, l.showPageNumber, prefs.showPageNumber,
                    { prefs.setShowPageNumber(it) }, searchId = "showPageNumber",
                )
            },
        ))

        SettingsSectionLabel(l.display)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.FormatPaint,
                    title = l.background,
                    options = listOf(
                        "black" to "Black", "white" to "White",
                        "gray" to "Gray", "system" to "Theme",
                    ),
                    current = prefs.mangaBackground,
                    onPicked = { prefs.setMangaBackground(it) },
                    searchId = "background",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.FilterBAndW,
                    title = l.colourFilter,
                    options = listOf(
                        "none" to "None", "grayscale" to "Grayscale",
                        "invert" to "Invert", "sepia" to "Sepia",
                    ),
                    current = prefs.colorFilter,
                    onPicked = { prefs.setColorFilter(it) },
                    searchId = "colourFilter",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.ScreenRotation,
                    title = l.orientationLock,
                    options = listOf(
                        "system" to "System", "portrait" to "Portrait",
                        "landscape" to "Landscape",
                    ),
                    current = prefs.orientation,
                    onPicked = { prefs.setOrientation(it) },
                    searchId = "orientationLock",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.VerticalSplit, l.doublePageLandscape,
                    prefs.doublePageLandscape,
                    { prefs.setDoublePageLandscape(it) },
                    subtitle = l.pairFacingPagesInALandscapeSpread,
                    searchId = "doublePageLandscape",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Crop, l.cropBorders, prefs.cropBorders,
                    { prefs.setCropBorders(it) },
                    subtitle = l.trimNearUniformEdgeMarginsFromAPage,
                    searchId = "cropBorders",
                )
            },
            {
                SettingsSliderRow(
                    title = l.preloadPages,
                    value = prefs.preloadCount.toDouble(),
                    min = 1.0, max = 8.0,
                    format = { "${it.toInt()}" },
                    onSave = { prefs.setPreloadCount(it.toInt()) },
                    divisions = 7,
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.ScreenLockPortrait, l.keepScreenOn, prefs.keepScreenOn,
                    { prefs.setKeepScreenOn(it) }, searchId = "keepScreenOn",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Fullscreen, l.readerFullscreen, prefs.fullscreen,
                    { prefs.setFullscreen(it) }, searchId = "readerFullscreen",
                )
            },
        ))

        SettingsSectionLabel(l.mangaTranslationSettings)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Translate,
                    title = "Source language",
                    options = K_SUBTITLE_LANGUAGES.map { it.iso1 to it.name },
                    current = prefs.mangaTranslationSourceLanguage,
                    onPicked = { prefs.setMangaTranslationSourceLanguage(it) },
                    searchId = "mangaTranslationSourceLanguage",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Translate,
                    title = "Target language",
                    options = K_SUBTITLE_LANGUAGES.map { it.iso1 to it.name },
                    current = prefs.mangaTranslationTargetLanguage,
                    onPicked = { prefs.setMangaTranslationTargetLanguage(it) },
                    searchId = "mangaTranslationTargetLanguage",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Translate,
                    title = l.mangaTranslationSettings,
                    options = MangaTranslationEngine.entries.map {
                        it to it.wireName.replaceFirstChar { c -> c.uppercase() }
                    },
                    current = prefs.mangaTranslationEngine,
                    onPicked = { prefs.setMangaTranslationEngine(it) },
                    searchId = "mangaTranslationEngine",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Translate,
                    title = "Online provider",
                    options = MangaOnlineTranslationProvider.entries.map {
                        it to it.wireName.replaceFirstChar { c -> c.uppercase() }
                    },
                    current = prefs.mangaOnlineTranslationProvider,
                    onPicked = { prefs.setMangaOnlineTranslationProvider(it) },
                    searchId = "mangaOnlineTranslationProvider",
                )
            },
            {
                SettingsSliderRow(
                    title = l.mangaTranslationAppearance,
                    value = prefs.mangaTranslationFontSize,
                    min = 8.0, max = 32.0,
                    format = { "${it.toInt()}" },
                    onSave = { prefs.setMangaTranslationFontSize(it) },
                    description = l.mangaTranslationAppearanceSubtitle,
                )
            },
            {
                SettingsSliderRow(
                    title = "Translation background opacity",
                    value = prefs.mangaTranslationBackgroundOpacity,
                    min = 0.0, max = 1.0,
                    format = { "${(it * 100).toInt()}%" },
                    onSave = { prefs.setMangaTranslationBackgroundOpacity(it) },
                )
            },
        ))
    }
}

// ── Novel reader ─────────────────────────────────────────────────────────────

@Composable
fun NovelReaderSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberReaderPrefs()

    SettingsPageColumn(title = l.settingsNovelReader, onBack = onBack) {
        SettingsSectionLabel(l.settingsPreview, first = true)
        SettingsCard(children = listOf(
            {
                Text(
                    text = l.theQuickBrownFox,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = when (prefs.fontFamily) {
                            "serif" -> FontFamily.Serif
                            "system" -> FontFamily.Default
                            else -> FontFamily.SansSerif
                        },
                        fontSize = prefs.fontSize.sp,
                        lineHeight = (prefs.fontSize * prefs.lineHeight).sp,
                    ),
                    modifier = Modifier.padding(
                        horizontal = prefs.marginWidth.coerceIn(12.0, 48.0).dp,
                        vertical = 16.dp,
                    ),
                )
            },
        ))

        SettingsSectionLabel(l.display)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.FontDownload,
                    title = l.font,
                    options = listOf(
                        "inter" to "Inter", "serif" to "Serif", "system" to "System",
                    ),
                    current = prefs.fontFamily,
                    onPicked = { prefs.setFontFamily(it) },
                    searchId = "font",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Style,
                    title = l.theme,
                    options = listOf(
                        "dark" to "Dark", "black" to "Black", "sepia" to "Sepia",
                        "gray" to "Gray", "paper" to "Paper",
                    ),
                    current = prefs.theme,
                    onPicked = { prefs.setTheme(it) },
                    searchId = "theme",
                )
            },
            {
                SettingsSliderRow(
                    title = l.fontSize,
                    value = prefs.fontSize,
                    min = 12.0, max = 28.0,
                    format = { "${it.toInt()}" },
                    onSave = { prefs.setFontSize(it) },
                )
            },
            {
                SettingsSliderRow(
                    title = l.lineHeight,
                    value = prefs.lineHeight,
                    min = 1.2, max = 2.4,
                    format = { "%.1f".format(it) },
                    onSave = { prefs.setLineHeight(it) },
                )
            },
            {
                SettingsSliderRow(
                    title = l.margin,
                    value = prefs.marginWidth,
                    min = 0.0, max = 48.0,
                    format = { "${it.toInt()}" },
                    onSave = { prefs.setMarginWidth(it) },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FormatAlignJustify, l.justifyText, prefs.textAlignJustify,
                    { prefs.setTextAlignJustify(it) }, searchId = "justifyText",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.FormatTextdirectionRToL,
                    title = l.textDirection,
                    options = listOf(
                        "auto" to "Auto", "ltr" to "Left to right", "rtl" to "Right to left",
                    ),
                    current = prefs.textDirection,
                    onPicked = { prefs.setTextDirection(it) },
                    searchId = "textDirection",
                )
            },
            {
                SettingsSliderRow(
                    title = l.paragraphSpacing,
                    value = prefs.paragraphSpacing,
                    min = 0.0, max = 24.0,
                    format = { "${it.toInt()}" },
                    onSave = { prefs.setParagraphSpacing(it) },
                )
            },
        ))

        SettingsSectionLabel(l.modeNovel)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.AutoStories, l.paginated, prefs.novelPaginated,
                    { prefs.setNovelPaginated(it) },
                    subtitle = l.bookStylePagesInsteadOfAContinuousScroll,
                    searchId = "paginated",
                )
            },
            {
                if (prefs.novelPaginated) {
                    SettingsToggleRow(
                        Icons.Outlined.AutoStories, l.paperPageTurn, prefs.novelPaperPageTurn,
                        { prefs.setNovelPaperPageTurn(it) }, searchId = "novelPaperPageTurn",
                    )
                }
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.ScreenLockPortrait, l.keepScreenOn, prefs.keepScreenOn,
                    { prefs.setKeepScreenOn(it) }, searchId = "keepScreenOn",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Fullscreen, l.readerFullscreen, prefs.fullscreen,
                    { prefs.setFullscreen(it) }, searchId = "readerFullscreen",
                )
            },
        ))

        // Extra real ReaderPrefs the Dart page keeps in the reader sheets.
        SettingsSectionLabel(l.display)
        SettingsCard(children = listOf(
            {
                SettingsSliderRow(
                    title = "Letter spacing",
                    value = prefs.letterSpacing,
                    min = 0.0, max = 2.0,
                    format = { "%.1f".format(it) },
                    onSave = { prefs.setLetterSpacing(it) },
                )
            },
            {
                SettingsSliderRow(
                    title = "Word spacing",
                    value = prefs.wordSpacing,
                    min = 0.0, max = 8.0,
                    format = { "%.1f".format(it) },
                    onSave = { prefs.setWordSpacing(it) },
                )
            },
            {
                SettingsSliderRow(
                    title = "Background opacity",
                    value = prefs.novelBgOpacity,
                    min = 0.0, max = 1.0,
                    format = { "${(it * 100).toInt()}%" },
                    onSave = { prefs.setNovelBgOpacity(it) },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Layers, "Auto-scroll button", prefs.autoScrollButton,
                    { prefs.setAutoScrollButton(it) }, searchId = "autoScrollButton",
                )
            },
            {
                SettingsSliderRow(
                    title = "Auto-scroll speed",
                    value = prefs.autoScrollSpeed,
                    min = 1.0, max = 10.0,
                    format = { "${it.toInt()}" },
                    onSave = { prefs.setAutoScrollSpeed(it) },
                    divisions = 9,
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Palette, "Volume-key paging", prefs.volumeKeyPaging,
                    { prefs.setVolumeKeyPaging(it) }, searchId = "volumeKeyPaging",
                )
            },
        ))
    }
}
