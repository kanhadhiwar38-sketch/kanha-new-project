/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/settings/settings_screen.dart (mobile hub navigation)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.settings

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.core.di.sl
import com.example.core.profiles.ViewerProfileStore
import com.example.features.auth.AccountScreen
import com.example.features.downloads.DownloadsScreen
import com.example.features.profiles.ViewerProfilesScreen
import com.example.features.sources.SourcesScreen
import com.example.features.stats.StatsScreen

private enum class SettingsDestination {
    HOME, PROFILES, ACCOUNT, CONNECTED, STATS, SOURCES, DOWNLOADS,
    APPEARANCE, PLAYER_APPEARANCE, INTERFACE, NAV_TABS, POSTERS,
    MANGA, NOVEL, PLAYBACK, GESTURES, SUBTITLES, ENGINE, PRIVACY, ABOUT,
}

/**
 * Dart: Profile tab = SettingsScreen(showBackButton: false) in the shell
 * IndexedStack; item taps push pages over the hub. This host keeps the same
 * drill-down stack inside the Profile tab.
 */
@Composable
fun SettingsHost(
    onOpenHistory: () -> Unit,
    onOpenNotifications: () -> Unit,
) {
    var stack by remember { mutableStateOf(listOf(SettingsDestination.HOME)) }
    val current = stack.last()
    val push: (SettingsDestination) -> Unit = { stack = stack + it }
    val back: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }

    if (stack.size > 1) {
        BackHandler { back() }
    }

    when (current) {
        SettingsDestination.HOME -> SettingsHomeScreen(
            onOpenPage = { page ->
                when (page) {
                    SettingsPageId.SOURCES -> push(SettingsDestination.SOURCES)
                    SettingsPageId.DOWNLOADS -> push(SettingsDestination.DOWNLOADS)
                    SettingsPageId.APPEARANCE -> push(SettingsDestination.APPEARANCE)
                    SettingsPageId.PLAYER_APPEARANCE -> push(SettingsDestination.PLAYER_APPEARANCE)
                    SettingsPageId.INTERFACE -> push(SettingsDestination.INTERFACE)
                    SettingsPageId.POSTERS -> push(SettingsDestination.POSTERS)
                    SettingsPageId.MANGA -> push(SettingsDestination.MANGA)
                    SettingsPageId.NOVEL -> push(SettingsDestination.NOVEL)
                    SettingsPageId.PLAYBACK -> push(SettingsDestination.PLAYBACK)
                    SettingsPageId.PLAYER_GESTURES -> push(SettingsDestination.GESTURES)
                    SettingsPageId.SUBTITLES -> push(SettingsDestination.SUBTITLES)
                    SettingsPageId.PLAYER_ENGINE -> push(SettingsDestination.ENGINE)
                    SettingsPageId.PRIVACY -> push(SettingsDestination.PRIVACY)
                    SettingsPageId.ABOUT -> push(SettingsDestination.ABOUT)
                    SettingsPageId.PROFILES -> push(SettingsDestination.PROFILES)
                    SettingsPageId.ACCOUNT -> push(SettingsDestination.ACCOUNT)
                    SettingsPageId.SERVICES -> push(SettingsDestination.CONNECTED)
                    SettingsPageId.HISTORY -> onOpenHistory()
                    SettingsPageId.NOTIFICATIONS -> onOpenNotifications()
                    SettingsPageId.WATCH_PARTY -> Unit
                }
            },
            onOpenProfiles = { push(SettingsDestination.PROFILES) },
            onOpenAccount = { push(SettingsDestination.ACCOUNT) },
            onOpenConnectedServices = { push(SettingsDestination.CONNECTED) },
            onOpenStats = { push(SettingsDestination.STATS) },
            onOpenHistory = onOpenHistory,
            onOpenNotifications = onOpenNotifications,
        )
        SettingsDestination.PROFILES -> ViewerProfilesScreen(onBack = back)
        SettingsDestination.ACCOUNT -> AccountScreen(
            onBack = back,
            onOpenLogin = { push(SettingsDestination.CONNECTED) },
            onOpenBackup = { push(SettingsDestination.PRIVACY) },
            onOpenPairTv = { push(SettingsDestination.CONNECTED) },
        )
        SettingsDestination.CONNECTED -> ConnectedServicesSettingsScreen(onBack = back)
        SettingsDestination.STATS -> StatsScreen(onBack = back)
        SettingsDestination.SOURCES -> SourcesScreen(onBack = back)
        SettingsDestination.DOWNLOADS -> DownloadsScreen(onBack = back)
        SettingsDestination.APPEARANCE -> AppearanceScreen(
            prefs = remember {
                AppearancePrefsBindingImpl(sl.getOrNull<ViewerProfileStore>() ?: ViewerProfileStore())
            },
            onBack = back,
        )
        SettingsDestination.PLAYER_APPEARANCE -> PlayerAppearanceSettingsScreen(onBack = back)
        SettingsDestination.INTERFACE -> InterfaceSettingsScreen(
            onBack = back,
            onOpenNavTabs = { push(SettingsDestination.NAV_TABS) },
            appearanceContent = {
                AppearanceScreen(
                    prefs = remember {
                        AppearancePrefsBindingImpl(
                            sl.getOrNull<ViewerProfileStore>() ?: ViewerProfileStore(),
                        )
                    },
                    interfaceOptions = true,
                )
            },
        )
        SettingsDestination.NAV_TABS -> NavTabsScreen(
            binding = remember { NavTabsBindingImpl() },
            onBack = back,
        )
        SettingsDestination.POSTERS -> PosterAppearanceSettingsScreen(onBack = back)
        SettingsDestination.MANGA -> MangaReaderSettingsScreen(onBack = back)
        SettingsDestination.NOVEL -> NovelReaderSettingsScreen(onBack = back)
        SettingsDestination.PLAYBACK -> PlaybackSettingsScreen(onBack = back)
        SettingsDestination.GESTURES -> PlayerGesturesSettingsScreen(onBack = back)
        SettingsDestination.SUBTITLES -> SubtitlesSettingsScreen(onBack = back)
        SettingsDestination.ENGINE -> PlayerEngineSettingsScreen(onBack = back)
        SettingsDestination.PRIVACY -> PrivacySettingsScreen(onBack = back)
        SettingsDestination.ABOUT -> AboutSettingsScreen(onBack = back)
    }
}
