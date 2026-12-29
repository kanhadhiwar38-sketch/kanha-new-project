/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/settings_hierarchy.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 */
package com.example.features.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.core.locale.localizedContextFor

enum class SettingsPageId(@StringRes val labelRes: Int) {
    PROFILES(R.string.settings_profiles),
    ACCOUNT(R.string.settings_account_name),
    SERVICES(R.string.settings_connected_services),
    WATCH_PARTY(R.string.watch_party),
    SOURCES(R.string.sources),
    HISTORY(R.string.history),
    DOWNLOADS(R.string.downloads),
    PLAYBACK(R.string.playback),
    PLAYER_APPEARANCE(R.string.settings_player_appearance),
    PLAYER_GESTURES(R.string.settings_gestures_controls),
    SUBTITLES(R.string.subtitles),
    PLAYER_ENGINE(R.string.settings_player_engine),
    MANGA(R.string.settings_manga_reader),
    NOVEL(R.string.settings_novel_reader),
    APPEARANCE(R.string.settings_appearance),
    INTERFACE(R.string.settings_section_interface),
    POSTERS(R.string.settings_poster_appearance),
    NOTIFICATIONS(R.string.notifications),
    PRIVACY(R.string.settings_privacy_advanced),
    ABOUT(R.string.about);

    @Composable
    fun label(): String = stringResource(labelRes)

    fun label(context: Context): String = localizedContextFor(context).getString(labelRes)
}

enum class SettingsGroup(
    @StringRes val labelRes: Int,
    val pages: List<SettingsPageId>,
) {
    ACCOUNT(
        R.string.settings_account_connectivity,
        listOf(
            SettingsPageId.PROFILES,
            SettingsPageId.ACCOUNT,
            SettingsPageId.SERVICES,
            SettingsPageId.WATCH_PARTY,
        ),
    ),
    CONTENT(
        R.string.settings_content_media,
        listOf(SettingsPageId.SOURCES, SettingsPageId.HISTORY, SettingsPageId.DOWNLOADS),
    ),
    PERSONALISATION(
        R.string.settings_personalisation,
        listOf(
            SettingsPageId.APPEARANCE,
            SettingsPageId.PLAYER_APPEARANCE,
            SettingsPageId.INTERFACE,
            SettingsPageId.POSTERS,
        ),
    ),
    READING(
        R.string.settings_section_reading,
        listOf(SettingsPageId.MANGA, SettingsPageId.NOVEL),
    ),
    PLAYBACK(
        R.string.settings_playback_player,
        listOf(
            SettingsPageId.PLAYBACK,
            SettingsPageId.PLAYER_GESTURES,
            SettingsPageId.SUBTITLES,
            SettingsPageId.PLAYER_ENGINE,
        ),
    ),
    GENERAL(
        R.string.settings_general,
        listOf(SettingsPageId.NOTIFICATIONS, SettingsPageId.PRIVACY, SettingsPageId.ABOUT),
    );

    @Composable
    fun label(): String = stringResource(labelRes)

    fun label(context: Context): String = localizedContextFor(context).getString(labelRes)

    companion object {
        fun forPage(page: SettingsPageId): SettingsGroup = entries.first { page in it.pages }
    }
}
