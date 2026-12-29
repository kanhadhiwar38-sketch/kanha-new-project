/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/appearance_screen.dart (preference calls)
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 * Wiring: val prefs = remember(profileStore) { AppearancePrefsBindingImpl(profileStore) }
 *         AppearanceScreen(prefs = prefs)
 */
package com.example.features.settings

import com.example.core.profiles.ViewerProfileStore
import com.example.core.ui.AnimationPrefs
import com.example.core.ui.BarMode
import com.example.core.ui.DetailPrefs
import com.example.core.ui.GlassPrefs
import com.example.core.ui.ListAnimStyle

class AppearancePrefsBindingImpl(
    private val profiles: ViewerProfileStore,
) : AppearancePrefsBinding {

    override suspend fun updateProfileTheme(
        accentColor: Int?,
        materialYou: Boolean?,
        amoled: Boolean?,
    ) {
        // false only means "profile not found" or "cloud save pending";
        // the Dart screen ignores it too.
        profiles.updateTheme(
            profileId = profiles.activeId,
            // Profiles store unsigned ARGB (Dart toARGB32). A plain toLong()
            // would sign-extend opaque colours into negative values.
            accentColor = accentColor?.let { it.toLong() and 0xFFFFFFFFL },
            materialYou = materialYou,
            amoled = amoled,
        )
    }

    override suspend fun setListAnimations(value: Boolean) {
        AnimationPrefs.setListAnimations(value)
    }

    override val animStyle: String
        get() = AnimationPrefs.style.wireName

    override suspend fun setAnimStyle(style: String) {
        val match = ListAnimStyle.entries.firstOrNull { it.wireName == style } ?: return
        AnimationPrefs.setStyle(match)
    }

    override val fadeListRemovals: Boolean
        get() = AnimationPrefs.fadeListRemovals

    override suspend fun setFadeListRemovals(value: Boolean) {
        AnimationPrefs.setFadeListRemovals(value)
    }

    override suspend fun setGlass(value: Boolean) {
        GlassPrefs.setGlass(value)
    }

    override suspend fun setBarMode(mode: BarMode) {
        GlassPrefs.setBarMode(mode)
    }

    override val reverseEpisodes: Boolean
        get() = DetailPrefs.reverseEpisodesDefault

    override suspend fun setReverseEpisodes(value: Boolean) {
        DetailPrefs.setReverseEpisodesDefault(value)
    }
}
