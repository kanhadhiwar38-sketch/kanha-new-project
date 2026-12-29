/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/l10n/ui_strings.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.locale

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.core.mode.ContentMode
import com.example.core.models.WatchStatus
import com.example.core.playback.SearchLayout
import com.example.core.repository.SourceOutcome
import com.example.core.theme.ThemeController
import com.example.core.ui.DockTab

/** Localized dock tab label (phone bottom bar). */
fun DockTab.localizedLabel(l10n: AppStrings): String = when (this) {
    DockTab.HOME -> l10n.home
    DockTab.MY_LIST -> l10n.myList
    DockTab.DOWNLOADS -> l10n.downloads
    DockTab.HISTORY -> l10n.history
    DockTab.SOURCES -> l10n.sources
    DockTab.SEARCH -> l10n.search
    DockTab.PROFILE -> l10n.profile
}

@Composable
fun DockTab.localizedLabel(): String = localizedLabel(appStrings())

fun DockTab.localizedLabel(context: Context): String = localizedLabel(context.l10n)

/** Localized search-results layout name. */
fun SearchLayout.localizedLabel(l10n: AppStrings): String = when (this) {
    SearchLayout.VERTICAL -> l10n.searchLayoutVertical
    SearchLayout.HORIZONTAL -> l10n.searchLayoutHorizontal
}

@Composable
fun SearchLayout.localizedLabel(): String = localizedLabel(appStrings())

/** Localized content-mode switcher label. */
fun ContentMode.localizedLabel(l10n: AppStrings): String = contentModeLabel(l10n, this)

@Composable
fun ContentMode.localizedLabel(): String = contentModeLabel(appStrings(), this)

fun contentModeLabel(l10n: AppStrings, mode: ContentMode): String = when (mode) {
    ContentMode.ANIME -> l10n.modeStreaming
    ContentMode.MANGA -> l10n.modeManga
    ContentMode.NOVEL -> l10n.modeNovel
}

fun contentModeContentNoun(l10n: AppStrings, mode: ContentMode): String = when (mode) {
    ContentMode.ANIME -> l10n.contentShows
    ContentMode.MANGA -> l10n.contentManga
    ContentMode.NOVEL -> l10n.contentNovels
}

fun sourceOutcomeLabel(l10n: AppStrings, outcome: SourceOutcome): String = when (outcome) {
    SourceOutcome.TIMEOUT -> l10n.sourceTimedOut
    SourceOutcome.BLOCKED -> l10n.blockedByTheSite
    else -> l10n.sourceCouldntBeReached
}

/** Settings hub section ids (stable; not shown to the user). */
object SettingsSection {
    const val ACCOUNT = "account"
    const val WATCH_PARTY = "watchParty"
    const val SOURCES = "sources"
    const val PLAYBACK = "playback"
    const val READING = "reading"
    const val HISTORY = "history"
    const val DOWNLOADS = "downloads"
    const val INTERFACE = "interface"
    const val NOTIFICATIONS = "notifications"
    const val ADVANCED = "advanced"
    const val ABOUT = "about"

    val order: List<String> = listOf(
        ACCOUNT,
        WATCH_PARTY,
        SOURCES,
        PLAYBACK,
        READING,
        HISTORY,
        DOWNLOADS,
        INTERFACE,
        NOTIFICATIONS,
        ADVANCED,
        ABOUT,
    )
}

fun settingsSectionTitle(l10n: AppStrings, section: String): String = when (section) {
    SettingsSection.ACCOUNT -> "Connected services"
    SettingsSection.WATCH_PARTY -> l10n.watchParty
    SettingsSection.SOURCES -> l10n.settingsSectionSources
    SettingsSection.PLAYBACK -> l10n.settingsSectionPlayback
    SettingsSection.READING -> l10n.settingsSectionReading
    SettingsSection.HISTORY -> l10n.settingsSectionHistory
    SettingsSection.DOWNLOADS -> l10n.settingsSectionDownloads
    SettingsSection.INTERFACE -> l10n.settingsSectionInterface
    SettingsSection.NOTIFICATIONS -> l10n.settingsSectionNotifications
    SettingsSection.ADVANCED -> l10n.settingsSectionAdvanced
    SettingsSection.ABOUT -> l10n.settingsSectionAbout
    else -> section
}

fun settingsSectionSummary(l10n: AppStrings, section: String): String = when (section) {
    SettingsSection.ACCOUNT -> l10n.connectionsTvSubtitle
    SettingsSection.WATCH_PARTY -> l10n.watchPartySubtitle
    SettingsSection.SOURCES -> l10n.settingsSectionSourcesSummary
    SettingsSection.PLAYBACK -> l10n.settingsSectionPlaybackSummary
    SettingsSection.READING -> l10n.settingsSectionReadingSummary
    SettingsSection.HISTORY -> l10n.settingsSectionHistorySummary
    SettingsSection.DOWNLOADS -> l10n.settingsSectionDownloadsSummary
    SettingsSection.INTERFACE -> l10n.settingsSectionInterfaceSummary
    SettingsSection.NOTIFICATIONS -> l10n.settingsSectionNotificationsSummary
    SettingsSection.ADVANCED -> l10n.settingsSectionAdvancedSummary
    SettingsSection.ABOUT -> l10n.settingsSectionAboutSummary
    else -> ""
}

fun settingsSectionIcon(section: String): ImageVector = when (section) {
    SettingsSection.ACCOUNT -> Icons.Rounded.SyncAlt
    SettingsSection.WATCH_PARTY -> Icons.Outlined.Groups
    SettingsSection.SOURCES -> Icons.Rounded.Dns
    SettingsSection.PLAYBACK -> Icons.Outlined.PlayCircleOutline
    SettingsSection.READING -> Icons.Outlined.MenuBook
    SettingsSection.HISTORY -> Icons.Rounded.History
    SettingsSection.DOWNLOADS -> Icons.Outlined.Download
    SettingsSection.INTERFACE -> Icons.Rounded.Tune
    SettingsSection.NOTIFICATIONS -> Icons.Outlined.NotificationsNone
    SettingsSection.ADVANCED -> Icons.Outlined.Build
    SettingsSection.ABOUT -> Icons.Outlined.Info
    else -> Icons.Outlined.Settings
}

fun themeAccentLabel(l10n: AppStrings): String = when (val preset = ThemeController.accentLabel) {
    "Wallpaper" -> l10n.accentWallpaper
    "Default" -> l10n.defaultLabel
    "Custom" -> l10n.custom
    else -> accentPresetLabel(l10n, preset)
}

fun accentPresetLabel(l10n: AppStrings, englishName: String): String = when (englishName) {
    "Coral" -> l10n.accentCoral
    "Blue" -> l10n.accentBlue
    "Violet" -> l10n.accentViolet
    "Emerald" -> l10n.accentEmerald
    "Amber" -> l10n.accentAmber
    "Rose" -> l10n.accentRose
    "Cyan" -> l10n.accentCyan
    "Crimson" -> l10n.accentCrimson
    else -> englishName
}

fun watchStatusLabel(
    l10n: AppStrings,
    s: WatchStatus,
    reading: Boolean,
): String = if (!reading) {
    when (s) {
        WatchStatus.PLANNING -> l10n.statusPlanToWatch
        WatchStatus.WATCHING -> l10n.statusWatching
        WatchStatus.COMPLETED -> l10n.statusCompleted
        WatchStatus.PAUSED -> l10n.statusPaused
        WatchStatus.DROPPED -> l10n.statusDropped
    }
} else {
    when (s) {
        WatchStatus.WATCHING -> l10n.statusReading
        WatchStatus.PLANNING -> l10n.statusPlanToRead
        WatchStatus.COMPLETED -> l10n.statusCompleted
        WatchStatus.PAUSED -> l10n.statusPaused
        WatchStatus.DROPPED -> l10n.statusDropped
    }
}

fun watchStatusShortLabel(
    l10n: AppStrings,
    s: WatchStatus,
    reading: Boolean,
): String = if (!reading) {
    when (s) {
        WatchStatus.PLANNING -> l10n.statusPlanning
        WatchStatus.WATCHING -> l10n.statusWatching
        WatchStatus.COMPLETED -> l10n.statusCompleted
        WatchStatus.PAUSED -> l10n.statusPaused
        WatchStatus.DROPPED -> l10n.statusDropped
    }
} else {
    when (s) {
        WatchStatus.WATCHING -> l10n.statusReading
        WatchStatus.PLANNING,
        WatchStatus.COMPLETED,
        WatchStatus.PAUSED,
        WatchStatus.DROPPED,
        -> watchStatusShortLabel(l10n, s, reading = false)
    }
}

fun localizeAuthError(l10n: AppStrings, error: String?): String? {
    if (error == null) return null
    return when (error) {
        "Invalid email or password" -> l10n.invalidEmailOrPassword
        "Authentication failed" -> l10n.authenticationFailed
        "Could not reconnect" -> l10n.couldNotReconnect
        "Sign up failed" -> l10n.signUpFailed
        "Something went wrong" -> l10n.somethingWentWrong
        "Couldn't update photo" -> l10n.couldntUpdatePhoto
        else -> error
    }
}

fun shaderStylePickerOptions(l10n: AppStrings): List<Pair<String, String>> = listOf(
    "off" to l10n.shaderOff,
    "a" to l10n.shaderStyleSharpenClean,
    "b" to l10n.shaderStyleDeblurSoft,
    "c" to l10n.shaderStyleDenoiseGrainy,
)

fun shaderTierPickerOptions(l10n: AppStrings): List<Pair<String, String>> = listOf(
    "mid" to l10n.shaderTierMidLight,
    "high" to l10n.shaderTierHighHeavy,
)

fun shaderStylePickerLabel(l10n: AppStrings, id: String): String =
    shaderStylePickerOptions(l10n).firstOrNull { it.first == id }?.second ?: l10n.shaderOff

fun shaderTierPickerLabel(l10n: AppStrings, tier: String): String =
    shaderTierPickerOptions(l10n).firstOrNull { it.first == tier }?.second ?: l10n.shaderTierMidLight

fun videoDecoderOptions(l10n: AppStrings): List<Pair<String, String>> = listOf(
    "copy" to l10n.decoderHardwareRecommended,
    "direct" to l10n.decoderHardwareFaster,
    "sw" to l10n.decoderSoftwareCompatible,
    "auto" to l10n.decoderAuto,
)

fun videoRendererOptions(l10n: AppStrings): List<Pair<String, String>> = listOf(
    "auto" to l10n.rendererAutoRecommended,
    "gpu" to l10n.rendererGpuStandard,
    "gpu-next" to l10n.rendererGpuNextExperimental,
    "mediacodec_embed" to l10n.rendererMediacodecEmbed,
)

fun closeConfirmPickerOptions(l10n: AppStrings): List<Pair<String, String>> = listOf(
    "double_back" to l10n.closeConfirmDoubleBackLabel,
    "confirm" to l10n.closeConfirmAskLabel,
    "direct" to l10n.closeConfirmExitImmediatelyLabel,
)
