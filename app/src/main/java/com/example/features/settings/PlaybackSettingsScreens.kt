/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/settings_playback.dart
 * (mobile pages: playback, playerAppearance, playerGestures, subtitles,
 * playerEngine)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-29), reviewed against core APIs.
 * Note: the Dart Player-controls reorder page and the Anime4K shader
 * download have no Kotlin counterpart yet, so those rows are omitted;
 * every control below reads and writes a real PlaybackPrefs value.
 */
package com.example.features.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.core.cache.MediaCache
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.locale.closeConfirmPickerOptions
import com.example.core.locale.shaderStylePickerLabel
import com.example.core.locale.shaderStylePickerOptions
import com.example.core.locale.shaderTierPickerLabel
import com.example.core.locale.shaderTierPickerOptions
import com.example.core.locale.videoDecoderOptions
import com.example.core.locale.videoRendererOptions
import com.example.core.playback.ExternalPlayer
import com.example.core.playback.K_BUNDLED_SUBTITLE_FONTS
import com.example.core.playback.K_PLAYER_INFO_FIELDS
import com.example.core.playback.K_SUBTITLE_LANGUAGES
import com.example.core.playback.PlaybackPrefs
import com.example.core.playback.PlayerUiConstants
import com.example.core.playback.languageByPref
import com.example.core.theme.AppColors
import com.example.core.ui.PerformancePrefs
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsSectionLabel
import com.example.core.ui.SettingsTile
import com.example.core.ui.SubtitleLanguagePickerSheet
import kotlinx.coroutines.launch

// ── Shared row helpers (also used by the reader / misc settings files) ──────

@Composable
internal fun SettingsPageColumn(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    SettingsScaffold(title = title, backgroundColor = AppColors.bg, onBack = onBack) { padding ->
        SettingsControls {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(top = 4.dp, bottom = 32.dp),
            ) { content() }
        }
    }
}

@Composable
internal fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    value: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
    searchId: String? = null,
) {
    SettingsTile(
        icon = icon,
        title = title,
        subtitle = subtitle,
        subtitleMaxLines = null,
        searchId = searchId,
        onClick = if (enabled) ({ onChange(!value) }) else null,
        trailing = {
            Switch(
                checked = value,
                onCheckedChange = if (enabled) onChange else null,
            )
        },
    )
}

@Composable
internal fun <T> SettingsPickerRow(
    icon: ImageVector,
    title: String,
    options: List<Pair<T, String>>,
    current: T,
    onPicked: (T) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
    searchId: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == current }?.second ?: current.toString()
    SettingsTile(
        icon = icon,
        title = title,
        subtitle = subtitle ?: label,
        subtitleMaxLines = null,
        searchId = searchId,
        valueText = if (subtitle == null) null else label,
        onClick = if (enabled) ({ open = true }) else null,
    )
    if (open) {
        SettingsOptionSheet(
            title = title,
            options = options.map { SettingsSheetOption(value = it.first, title = it.second) },
            current = current,
            onSelected = onPicked,
            onDismiss = { open = false },
        )
    }
}

@Composable
internal fun SettingsSliderRow(
    title: String,
    value: Double,
    min: Double,
    max: Double,
    format: (Double) -> String,
    onSave: (Double) -> Unit,
    divisions: Int? = null,
    description: String? = null,
) {
    var local by remember(title) { mutableDoubleStateOf(value.coerceIn(min, max)) }
    SettingsSlider(
        title = title,
        value = local,
        min = min,
        max = max,
        format = format,
        description = description,
        divisions = divisions,
        onChanged = { local = it },
        onChangeEnd = { onSave(it) },
    )
}

@Composable
internal fun rememberPlaybackPrefs(): PlaybackPrefs =
    remember { sl.getOrNull<PlaybackPrefs>() ?: PlaybackPrefs() }

// ── Playback ─────────────────────────────────────────────────────────────────

@Composable
fun PlaybackSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberPlaybackPrefs()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh

    SettingsPageColumn(title = l.playback, onBack = onBack) {
        SettingsSectionLabel(l.qualityAndAudio, first = true)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.HighQuality,
                    title = l.defaultQuality,
                    options = listOf(
                        "auto" to "Auto", "highest" to "Highest",
                        "1080p" to "1080p", "720p" to "720p", "480p" to "480p",
                    ),
                    current = prefs.defaultQuality,
                    onPicked = { prefs.defaultQuality = it; bump() },
                    searchId = "defaultQuality",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Subtitles,
                    title = l.defaultAudioAnimeSubDub,
                    options = listOf("sub" to "Sub", "dub" to "Dub"),
                    current = prefs.defaultCategory,
                    onPicked = { prefs.defaultCategory = it; bump() },
                    searchId = "defaultAudioAnimeSubDub",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Speed,
                    title = l.defaultSpeed,
                    options = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0)
                        .map { it to if (it == 1.0) "1x" else "${it}x" },
                    current = prefs.defaultSpeed,
                    onPicked = { prefs.defaultSpeed = it; bump() },
                    searchId = "defaultSpeed",
                )
            },
        ))

        SettingsSectionLabel(l.playback)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.PlayCircleOutline, l.resumePlayback, prefs.autoResume,
                    { prefs.autoResume = it; bump() },
                    subtitle = l.continueFromWhereYouLeftOff, searchId = "resumePlayback",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.askBeforeJumping, prefs.askOnJump,
                    { prefs.askOnJump = it; bump() },
                    subtitle = l.askBeforeJumpingSubtitle, searchId = "askBeforeJumping",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.PlayCircleOutline, l.autoAddToMyList, prefs.autoAddToMyList,
                    { prefs.autoAddToMyList = it; bump() },
                    subtitle = l.addATitleToMyListWhenYouStartWatchingIt,
                    searchId = "autoAddToMyList",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Tune, l.autoTrack, prefs.autoTrack,
                    { prefs.autoTrack = it; bump() },
                    subtitle = l.autoTrackSubtitle, searchId = "autoTrack",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.CloseFullscreen,
                    title = l.closeConfirmation,
                    options = closeConfirmPickerOptions(l),
                    current = prefs.closeConfirmation,
                    onPicked = { prefs.closeConfirmation = it; bump() },
                    searchId = "closeConfirmation",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.ScreenLockPortrait, l.keepScreenOn, prefs.keepScreenOn,
                    { prefs.keepScreenOn = it; bump() }, searchId = "keepScreenOn",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Shield, l.settingsContentWarnings, prefs.parentalGuide,
                    { prefs.parentalGuide = it; bump() },
                    subtitle = l.settingsContentWarningsDescription,
                    searchId = "settingsContentWarnings",
                )
            },
        ))

        SettingsSectionLabel(l.settingsEpisodeTransitions)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.PlayCircleOutline, l.autoplayNextEpisode, prefs.autoplayNext,
                    { prefs.autoplayNext = it; bump() }, searchId = "autoplayNextEpisode",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Info, l.showNextEpisodePopup, prefs.showNextEpisodePopup,
                    { prefs.showNextEpisodePopup = it; bump() },
                    subtitle = l.showNextEpisodePopupDescription,
                    searchId = "showNextEpisodePopup",
                )
            },
            {
                if (prefs.showNextEpisodePopup) {
                    SettingsSliderRow(
                        title = l.nextEpisodeCountdown,
                        value = prefs.nextEpisodeCountdownSeconds.toDouble(),
                        min = PlaybackPrefs.NEXT_EPISODE_COUNTDOWN_MIN.toDouble(),
                        max = PlaybackPrefs.NEXT_EPISODE_COUNTDOWN_MAX.toDouble(),
                        format = { l.secondsShort(it.toInt()) },
                        onSave = { prefs.nextEpisodeCountdownSeconds = it.toInt(); bump() },
                        divisions = PlaybackPrefs.NEXT_EPISODE_COUNTDOWN_MAX -
                            PlaybackPrefs.NEXT_EPISODE_COUNTDOWN_MIN,
                    )
                }
            },
        ))

        SettingsSectionLabel(l.settingsAutoSkip)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.autoSkipFillerEpisodes, prefs.autoSkipFiller,
                    { prefs.autoSkipFiller = it; bump() },
                    subtitle = l.autoSkipFillerSubtitle, searchId = "autoSkipFillerEpisodes",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.skipIntroButton, prefs.skipIntro,
                    { prefs.skipIntro = it; bump() },
                    subtitle = l.showSkipOpeningEndingOnAnimeWhenDetected,
                    searchId = "skipIntroButton",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.autoSkipOpening, prefs.autoSkipOp,
                    { prefs.autoSkipOp = it; bump() },
                    subtitle = l.jumpPastTheOPOnItsOwnNoTap, searchId = "autoSkipOpening",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.autoSkipRecap, prefs.autoSkipRecap,
                    { prefs.autoSkipRecap = it; bump() },
                    subtitle = l.jumpPastThePreviouslyOnRecapNoTap, searchId = "autoSkipRecap",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.autoSkipEnding, prefs.autoSkipEd,
                    { prefs.autoSkipEd = it; bump() },
                    subtitle = l.jumpPastTheEDOnItsOwnNoTap, searchId = "autoSkipEnding",
                )
            },
        ))

        SettingsSectionLabel(l.display)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.PlayCircleOutline, l.autoplayTrailer, prefs.autoplayTrailer,
                    { prefs.autoplayTrailer = it; bump() },
                    subtitle = l.playATitleSTrailerOnItsDetailPage, searchId = "autoplayTrailer",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.HighQuality, l.playTrailersInHD, prefs.trailerHd,
                    { prefs.trailerHd = it; bump() },
                    subtitle = l.playTrailersInHDSubtitle, searchId = "playTrailersInHD",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.CloseFullscreen, l.inAppMiniPlayer, prefs.inAppMiniPlayer,
                    { prefs.inAppMiniPlayer = it; bump() },
                    subtitle = l.inAppMiniPlayerSubtitle, searchId = "inAppMiniPlayer",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.PictureInPictureAlt, l.autoPictureInPicture, prefs.autoPip,
                    { prefs.autoPip = it; bump() },
                    subtitle = l.shrinkToAFloatingWindowWhenYouLeaveTheApp,
                    searchId = "autoPictureInPicture",
                )
            },
        ))
    }
}

// ── Player appearance ────────────────────────────────────────────────────────

@Composable
fun PlayerAppearanceSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberPlaybackPrefs()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    val locked = PerformancePrefs.enabled
    var infoOpen by remember { mutableStateOf(false) }

    SettingsPageColumn(title = l.settingsPlayerAppearance, onBack = onBack) {
        SettingsSectionLabel(l.display, first = true)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.VideoSettings,
                    title = l.playerUiStyle,
                    options = listOf(
                        PlayerUiConstants.PLAYER_UI_CLASSIC to l.playerUiClassic,
                        PlayerUiConstants.PLAYER_UI_GLASS_DOCK to l.playerUiGlassDock,
                    ),
                    current = prefs.playerUiStyle,
                    onPicked = { prefs.playerUiStyle = it; bump() },
                    enabled = !locked, searchId = "playerUiStyle",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Tune,
                    title = l.playerGlassBlur,
                    options = listOf(
                        PlayerUiConstants.PLAYER_GLASS_OFF to l.off,
                        PlayerUiConstants.PLAYER_GLASS_AUTO to l.auto,
                        PlayerUiConstants.PLAYER_GLASS_LIVE to l.playerGlassLive,
                    ),
                    current = prefs.playerGlassBlur,
                    onPicked = { prefs.playerGlassBlur = it; bump() },
                    subtitle = l.playerGlassBlurHelp,
                    enabled = !locked, searchId = "playerGlassBlur",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Tune,
                    title = l.seekbarStyle,
                    options = listOf(
                        PlayerUiConstants.SEEKBAR_STYLE_NORMAL to l.seekbarStyleNormal,
                        PlayerUiConstants.SEEKBAR_STYLE_WAVY to l.seekbarStyleWavy,
                    ),
                    current = prefs.seekbarStyle,
                    onPicked = { prefs.seekbarStyle = it; bump() },
                    enabled = !locked, searchId = "seekbarStyle",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.CloseFullscreen, l.portraitVideoEdgeToEdge,
                    prefs.portraitVideoEdgeToEdge,
                    { prefs.portraitVideoEdgeToEdge = it; bump() },
                    searchId = "portraitVideoEdgeToEdge",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.ScreenLockPortrait, l.playerRespectNotch,
                    prefs.playerRespectNotch,
                    { prefs.playerRespectNotch = it; bump() },
                    subtitle = l.playerRespectNotchHelp, searchId = "playerRespectNotch",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Tune,
                    title = l.playerSheetSide,
                    options = listOf(
                        PlayerUiConstants.PLAYER_SHEET_BOTTOM to l.sheetSideBottom,
                        PlayerUiConstants.PLAYER_SHEET_LEFT to l.sheetSideLeft,
                        PlayerUiConstants.PLAYER_SHEET_RIGHT to l.sheetSideRight,
                    ),
                    current = prefs.playerSheetSide,
                    onPicked = { prefs.playerSheetSide = it; bump() },
                    subtitle = l.playerSheetSideHelp, searchId = "playerSheetSide",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.PlayCircleOutline, l.ambientPlayer, prefs.ambientPlayer,
                    { prefs.ambientPlayer = it; bump() },
                    subtitle = l.ambientPlayerDescription,
                    enabled = !locked, searchId = "ambientPlayer",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.PlayCircleOutline, "Ambient in landscape",
                    prefs.ambientLandscape,
                    { prefs.ambientLandscape = it; bump() },
                    subtitle = "Soft glow around the video in fullscreen",
                    enabled = !locked, searchId = "ambientLandscape",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.CloseFullscreen,
                    title = "Default aspect ratio",
                    options = listOf("fit" to "Fit", "zoom" to "Zoom", "stretch" to "Stretch"),
                    current = prefs.defaultAspect,
                    onPicked = { prefs.defaultAspect = it; bump() },
                    searchId = "defaultAspect",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.ScreenLockPortrait,
                    title = l.orientationLock,
                    options = listOf(
                        "landscape" to "Landscape",
                        "portrait" to "Portrait",
                        "system" to "System",
                    ),
                    current = prefs.playerOrientation,
                    onPicked = { prefs.playerOrientation = it; bump() },
                    searchId = "orientationLock",
                )
            },
        ))

        SettingsSectionLabel(l.playerInfoOverlay)
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.Info,
                    title = l.playerInfoOverlay,
                    subtitle = if (prefs.playerInfoFields.isEmpty()) l.playerInfoOff
                    else l.playerInfoFieldsCount(prefs.playerInfoFields.size),
                    searchId = "playerInfoOverlay",
                    onClick = { infoOpen = true },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.HighQuality, l.showQualityLabel, prefs.alwaysShowQuality,
                    { prefs.alwaysShowQuality = it; bump() },
                    subtitle = l.plainQualityTextEG1080pOnTheTopBarRight,
                    searchId = "showQualityLabel",
                )
            },
        ))
    }

    if (infoOpen) {
        val selected = remember { mutableStateOf(prefs.playerInfoFields.toSet()) }
        AlertDialog(
            onDismissRequest = { infoOpen = false },
            title = { Text(l.playerInfoOverlay) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(l.pickWhatShowsOverVideo)
                    for ((key, label) in K_PLAYER_INFO_FIELDS) {
                        SettingsTile(
                            icon = Icons.Rounded.Check,
                            title = label,
                            onClick = {
                                selected.value =
                                    if (key in selected.value) selected.value - key
                                    else selected.value + key
                            },
                            trailing = {
                                Checkbox(
                                    checked = key in selected.value,
                                    onCheckedChange = { checked ->
                                        selected.value =
                                            if (checked) selected.value + key
                                            else selected.value - key
                                    },
                                )
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    prefs.playerInfoFields = K_PLAYER_INFO_FIELDS
                        .map { it.first }
                        .filter { it in selected.value }
                    infoOpen = false
                    bump()
                }) { Text(l.save) }
            },
            dismissButton = {
                TextButton(onClick = { infoOpen = false }) { Text(l.cancel) }
            },
        )
    }
}

// ── Gestures & controls ──────────────────────────────────────────────────────

@Composable
fun PlayerGesturesSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberPlaybackPrefs()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    val skipOptions = listOf(5, 10, 15, 30).map { it to "${it}s" }

    SettingsPageColumn(title = l.settingsGesturesControls, onBack = onBack) {
        SettingsSectionLabel(l.sectionGestures, first = true)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.TouchApp,
                    title = l.doubleTapSkip,
                    options = skipOptions,
                    current = prefs.doubleTapSeconds,
                    onPicked = { prefs.doubleTapSeconds = it; bump() },
                    searchId = "doubleTapSkip",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.TouchApp, l.gestureControls, prefs.gestureControls,
                    { prefs.gestureControls = it; bump() },
                    subtitle = l.swipeLeftForBrightnessRightForVolume,
                    searchId = "gestureControls",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.TouchApp, l.swipeToSeek, prefs.swipeSeek,
                    { prefs.swipeSeek = it; bump() },
                    subtitle = l.dragLeftOrRightAcrossTheVideoToScrub, searchId = "swipeToSeek",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Speed, l.holdFor2Speed, prefs.holdSpeed,
                    { prefs.holdSpeed = it; bump() },
                    subtitle = l.longPressTheVideoToPlayAt2WhileHeld, searchId = "holdFor2Speed",
                )
            },
        ))

        SettingsSectionLabel(l.sectionPlayer)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.megaskipButton, prefs.megaSkip,
                    { prefs.megaSkip = it; bump() },
                    subtitle = l.aJumpForwardButtonInThePlayerAnyVideo,
                    searchId = "megaskipButton",
                )
            },
            {
                if (prefs.megaSkip) {
                    SettingsSliderRow(
                        title = l.megaSkipDuration,
                        value = prefs.megaSkipSeconds.toDouble(),
                        min = PlaybackPrefs.MEGA_SKIP_MIN.toDouble(),
                        max = PlaybackPrefs.MEGA_SKIP_MAX.toDouble(),
                        format = { l.secondsShort(it.toInt()) },
                        onSave = { prefs.megaSkipSeconds = it.toInt(); bump() },
                    )
                }
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.FastForward, l.seekButton, prefs.seekButtons,
                    { prefs.seekButtons = it; bump() },
                    subtitle = l.seekButtonDescription, searchId = "seekButton",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.FastForward,
                    title = l.seekButtonDuration,
                    options = skipOptions,
                    current = prefs.tvSeekSeconds,
                    onPicked = { prefs.tvSeekSeconds = it; bump() },
                    searchId = "seekButtonDuration",
                )
            },
        ))
    }
}

// ── Subtitles ────────────────────────────────────────────────────────────────

@Composable
fun SubtitlesSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberPlaybackPrefs()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    var langOpen by remember { mutableStateOf(false) }
    var apiKeyOpen by remember { mutableStateOf(false) }
    var subDlOpen by remember { mutableStateOf(false) }

    SettingsPageColumn(title = l.subtitles, onBack = onBack) {
        SettingsSectionLabel(l.subtitleStyle, first = true)
        SettingsCard(children = listOf(
            {
                SettingsToggleRow(
                    Icons.Outlined.Subtitles, l.styledSubtitlesLibass, prefs.styledSubtitles,
                    { prefs.styledSubtitles = it; bump() },
                    subtitle = l.styledSubtitlesLibassSubtitlePlayback,
                    searchId = "styledSubtitlesLibass",
                )
            },
            {
                SettingsSliderRow(
                    title = l.subtitleSize,
                    value = prefs.subtitleScale,
                    min = 0.5, max = 2.0,
                    format = { "${(it * 100).toInt()}%" },
                    onSave = { prefs.subtitleScale = it; bump() },
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Subtitles,
                    title = l.font,
                    options = K_BUNDLED_SUBTITLE_FONTS.map {
                        it to if (it.isEmpty()) l.auto else it
                    },
                    current = prefs.subtitleFont,
                    onPicked = { prefs.subtitleFont = it; bump() },
                    searchId = "subtitleFont",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Subtitles, "Subtitle background", prefs.subtitleBackground,
                    { prefs.subtitleBackground = it; bump() },
                    searchId = "subtitleBackground",
                )
            },
            {
                SettingsSliderRow(
                    title = "Background opacity",
                    value = prefs.subtitleBgOpacity,
                    min = 0.0, max = 1.0,
                    format = { "${(it * 100).toInt()}%" },
                    onSave = { prefs.subtitleBgOpacity = it; bump() },
                )
            },
            {
                SettingsSliderRow(
                    title = "Outline width",
                    value = prefs.subtitleOutlineWidth,
                    min = 0.0, max = 8.0,
                    format = { "%.1f".format(it) },
                    onSave = { prefs.subtitleOutlineWidth = it; bump() },
                )
            },
            {
                SettingsSliderRow(
                    title = "Text opacity",
                    value = prefs.subtitleTextOpacity,
                    min = 0.1, max = 1.0,
                    format = { "${(it * 100).toInt()}%" },
                    onSave = { prefs.subtitleTextOpacity = it; bump() },
                )
            },
            {
                SettingsSliderRow(
                    title = "Position",
                    value = prefs.subtitlePosition.toDouble(),
                    min = 0.0, max = 100.0,
                    format = { "${it.toInt()}%" },
                    onSave = { prefs.subtitlePosition = it.toInt(); bump() },
                    divisions = 100,
                )
            },
            {
                SettingsSliderRow(
                    title = l.subtitleDelay,
                    value = prefs.subtitleDelaySeconds,
                    min = -10.0, max = 10.0,
                    format = { "%.1fs".format(it) },
                    onSave = { prefs.subtitleDelaySeconds = it; bump() },
                )
            },
        ))

        SettingsSectionLabel(l.languages)
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.Language,
                    title = l.subtitleLanguage,
                    subtitle = when (prefs.subtitlePreference) {
                        "" -> l.auto
                        "off" -> l.off
                        else -> languageByPref(prefs.subtitlePreference)?.name
                            ?: prefs.subtitlePreference.uppercase()
                    },
                    searchId = "subtitleLanguage",
                    onClick = { langOpen = true },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Translate, l.autoTranslateSubtitles,
                    prefs.autoTranslateSubtitles,
                    { prefs.autoTranslateSubtitles = it; bump() },
                    searchId = "autoTranslateSubtitles",
                )
            },
            {
                if (prefs.autoTranslateSubtitles) {
                    SettingsPickerRow(
                        icon = Icons.Outlined.Translate,
                        title = l.translateSubtitlesTo,
                        options = K_SUBTITLE_LANGUAGES.map { it.iso1 to it.name },
                        current = prefs.translateSubtitleTo,
                        onPicked = { prefs.translateSubtitleTo = it; bump() },
                        subtitle = if (prefs.translateSubtitleTo.isEmpty()) l.pickALanguage
                        else languageByPref(prefs.translateSubtitleTo)?.name
                            ?: prefs.translateSubtitleTo.uppercase(),
                        searchId = "translateSubtitlesTo",
                    )
                }
            },
        ))

        SettingsSectionLabel(l.downloads)
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.Key,
                    title = l.opensubtitlesAPIKey,
                    subtitle = if (prefs.subtitleApiKey.isBlank()) l.off else "••••",
                    searchId = "opensubtitlesAPIKey",
                    onClick = { apiKeyOpen = true },
                )
            },
            {
                SettingsTile(
                    icon = Icons.Outlined.Key,
                    title = "SubDL API key",
                    subtitle = if (prefs.subDlApiKey.isBlank()) l.off else "••••",
                    searchId = "subdlAPIKey",
                    onClick = { subDlOpen = true },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Subtitles, l.autoDownloadSubtitles,
                    prefs.autoDownloadSubtitles,
                    { prefs.autoDownloadSubtitles = it; bump() },
                    subtitle = l.whenTheSourceHasNoSubtitleInYourLanguage,
                    searchId = "autoDownloadSubtitles",
                )
            },
        ))
    }

    if (langOpen) {
        SubtitleLanguagePickerSheet(
            current = prefs.subtitlePreference,
            onSelect = { prefs.subtitlePreference = it; langOpen = false; bump() },
            onDismiss = { langOpen = false },
        )
    }
    if (apiKeyOpen) {
        ApiKeyDialog(
            title = l.opensubtitlesAPIKey,
            initial = prefs.subtitleApiKey,
            help = "Create a free key at opensubtitles.com → Consumers.",
            onDismiss = { apiKeyOpen = false },
            onSave = { prefs.subtitleApiKey = it; apiKeyOpen = false; bump() },
        )
    }
    if (subDlOpen) {
        ApiKeyDialog(
            title = "SubDL API key",
            initial = prefs.subDlApiKey,
            help = "A free key from subdl.com (API). Needed to search SubDL in the player.",
            onDismiss = { subDlOpen = false },
            onSave = { prefs.subDlApiKey = it; subDlOpen = false; bump() },
        )
    }
}

@Composable
private fun ApiKeyDialog(
    title: String,
    initial: String,
    help: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val l = appStrings()
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(l.apiKeyLabel) },
                    placeholder = { Text(l.pasteYourKey) },
                    singleLine = true,
                )
                Text(help, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim()) }) { Text(l.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(l.cancel) }
        },
    )
}

// ── Player engine ────────────────────────────────────────────────────────────

@Composable
fun PlayerEngineSettingsScreen(onBack: () -> Unit) {
    val l = appStrings()
    val prefs = rememberPlaybackPrefs()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh

    var players by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var playerOpen by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { cacheBytes = MediaCache.sizeBytes(context) }

    SettingsPageColumn(title = l.settingsPlayerEngine, onBack = onBack) {
        SettingsSectionLabel(l.sectionPlayer, first = true)
        SettingsCard(children = listOf(
            {
                SettingsTile(
                    icon = Icons.Outlined.PlayCircleOutline,
                    title = l.defaultPlayer,
                    subtitle = when {
                        prefs.externalPlayerPackage.isEmpty() -> l.mpvPlayer
                        prefs.externalPlayerPackage == PlaybackPrefs.ANDROID_PLAYER_ID ->
                            l.androidPlayer
                        else -> prefs.externalPlayerLabel.ifEmpty {
                            prefs.externalPlayerPackage
                        }
                    },
                    searchId = "defaultPlayer",
                    onClick = {
                        scope.launch {
                            val installed = ExternalPlayer().installed()
                            if (installed.isEmpty()) {
                                Toast.makeText(
                                    context, l.noOtherVideoAppsFound, Toast.LENGTH_SHORT,
                                ).show()
                            }
                            players = listOf(
                                PlaybackPrefs.ANDROID_PLAYER_ID to l.androidPlayer,
                                "" to l.mpvPlayer,
                            ) + installed.map {
                                it.packageName to
                                    if (it.known) it.label
                                    else it.label + l.noSubsResumeSuffix
                            }
                            playerOpen = true
                        }
                    },
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.PlayCircleOutline, l.autoPlayerFallback,
                    prefs.autoPlayerFallback,
                    { prefs.autoPlayerFallback = it; bump() },
                    subtitle = l.autoPlayerFallbackDescription, searchId = "autoPlayerFallback",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Info, l.serverFailToast, prefs.serverFailToast,
                    { prefs.serverFailToast = it; bump() },
                    subtitle = l.serverFailToastDescription, searchId = "serverFailToast",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.VideoSettings,
                    title = l.videoDecoder,
                    options = videoDecoderOptions(l),
                    current = prefs.videoDecoder,
                    onPicked = { prefs.videoDecoder = it; bump() },
                    searchId = "videoDecoder",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.VideoSettings,
                    title = l.videoRenderer,
                    options = videoRendererOptions(l),
                    current = prefs.videoOutput,
                    onPicked = { prefs.videoOutput = it; bump() },
                    searchId = "videoRenderer",
                )
            },
        ))

        SettingsSectionLabel(l.anime4kEnhancement)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Tune,
                    title = l.anime4kEnhancement,
                    options = shaderStylePickerOptions(l),
                    current = prefs.videoShaderStyle,
                    onPicked = { prefs.videoShaderStyle = it; bump() },
                    subtitle = shaderStylePickerLabel(l, prefs.videoShaderStyle),
                    searchId = "anime4kEnhancement",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Tune,
                    title = l.anime4kGPUTier,
                    options = shaderTierPickerOptions(l),
                    current = prefs.videoShaderTier,
                    onPicked = { prefs.videoShaderTier = it; bump() },
                    subtitle = shaderTierPickerLabel(l, prefs.videoShaderTier),
                    searchId = "anime4kGPUTier",
                )
            },
        ))

        SettingsSectionLabel(l.sectionCache)
        SettingsCard(children = listOf(
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Tune,
                    title = l.bufferCacheSize,
                    options = listOf(
                        "low" to l.bufferSizeLow,
                        "default" to l.bufferSizeDefault,
                        "high" to l.bufferSizeHigh,
                        "max" to l.bufferLengthMax,
                    ),
                    current = prefs.videoBufferSize,
                    onPicked = { prefs.videoBufferSize = it; bump() },
                    searchId = "bufferAndCache",
                )
            },
            {
                SettingsPickerRow(
                    icon = Icons.Outlined.Tune,
                    title = l.bufferSectionBuffer,
                    options = listOf(
                        "low" to l.bufferLengthLow,
                        "default" to l.bufferLengthDefault,
                        "high" to l.bufferLengthHigh,
                        "max" to l.bufferLengthMax,
                    ),
                    current = prefs.videoBufferLength,
                    onPicked = { prefs.videoBufferLength = it; bump() },
                    searchId = "bufferLength",
                )
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Tune, l.customBuffer, prefs.customBufferEnabled,
                    {
                        if (it) prefs.seedCustomBufferFromPresetsIfNew()
                        prefs.customBufferEnabled = it
                        bump()
                    },
                    subtitle = if (prefs.customBufferEnabled) l.customBufferSummaryOn
                    else l.customBufferSummaryOff,
                    searchId = "customBuffer",
                )
            },
            {
                if (prefs.customBufferEnabled) {
                    Column {
                        SettingsSliderRow(
                            title = "Minimum buffer",
                            value = prefs.customBufMinSecs.toDouble(),
                            min = 5.0, max = 300.0,
                            format = { l.secondsShort(it.toInt()) },
                            onSave = { prefs.customBufMinSecs = it.toInt(); bump() },
                        )
                        SettingsSliderRow(
                            title = "Maximum buffer",
                            value = prefs.customBufMaxSecs.toDouble(),
                            min = 5.0, max = 600.0,
                            format = { l.secondsShort(it.toInt()) },
                            onSave = { prefs.customBufMaxSecs = it.toInt(); bump() },
                        )
                        SettingsSliderRow(
                            title = "Start buffer",
                            value = prefs.customBufStartSecs.toDouble(),
                            min = 1.0, max = 30.0,
                            format = { l.secondsShort(it.toInt()) },
                            onSave = { prefs.customBufStartSecs = it.toInt(); bump() },
                            divisions = 29,
                        )
                        SettingsSliderRow(
                            title = "Rebuffer",
                            value = prefs.customBufRebufferSecs.toDouble(),
                            min = 1.0, max = 60.0,
                            format = { l.secondsShort(it.toInt()) },
                            onSave = { prefs.customBufRebufferSecs = it.toInt(); bump() },
                            divisions = 59,
                        )
                        SettingsSliderRow(
                            title = "Back buffer",
                            value = prefs.customBufBackSecs.toDouble(),
                            min = 0.0, max = 120.0,
                            format = { l.secondsShort(it.toInt()) },
                            onSave = { prefs.customBufBackSecs = it.toInt(); bump() },
                            divisions = 120,
                        )
                        SettingsSliderRow(
                            title = "Buffer memory",
                            value = prefs.customBufMemoryMb.toDouble(),
                            min = 32.0, max = 512.0,
                            format = { "${it.toInt()} MB" },
                            onSave = { prefs.customBufMemoryMb = it.toInt(); bump() },
                        )
                        SettingsTile(
                            icon = Icons.Outlined.Tune,
                            title = l.bufferResetDefaults,
                            onClick = { prefs.resetCustomBuffer(); bump() },
                        )
                    }
                }
            },
            {
                SettingsToggleRow(
                    Icons.Outlined.Tune, "Pre-cache next episode",
                    prefs.cacheNextEpisodeEarly,
                    { prefs.cacheNextEpisodeEarly = it; bump() },
                    searchId = "cacheNextEpisodeEarly",
                )
            },
            {
                SettingsTile(
                    icon = Icons.Outlined.Tune,
                    title = l.clearImageVideoCache,
                    subtitle = cacheBytes?.let { MediaCache.formatBytes(it) },
                    searchId = "clearImageVideoCache",
                    onClick = {
                        scope.launch {
                            MediaCache.clear(context)
                            cacheBytes = MediaCache.sizeBytes(context)
                            Toast.makeText(context, l.cacheCleared, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            },
        ))
    }

    if (playerOpen) {
        SettingsOptionSheet(
            title = l.defaultPlayer,
            options = players.map { SettingsSheetOption(value = it.first, title = it.second) },
            current = prefs.externalPlayerPackage,
            onSelected = { picked ->
                val label = when {
                    picked.isEmpty() -> ""
                    picked == PlaybackPrefs.ANDROID_PLAYER_ID -> l.androidPlayer
                    else -> players.firstOrNull { it.first == picked }?.second
                        ?.removeSuffix(l.noSubsResumeSuffix) ?: ""
                }
                prefs.setExternalPlayer(picked, label)
                bump()
            },
            onDismiss = { playerOpen = false },
        )
    }
}
