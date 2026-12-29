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
 */
package com.example.features.settings

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.example.core.di.sl
import com.example.core.locale.localizedLabel
import com.example.core.ui.DockTab
import com.example.core.ui.GlassQuality
import com.example.core.ui.NavBarStyle
import com.example.core.ui.NavPrefs
import com.example.features.shell.DockIcon
import com.example.features.shell.dockGlyphFor

/**
 * [NavTabsBinding] backed by [NavPrefs]. Tab ids are [DockTab.wireName]s, the
 * same strings persisted in the `nav_prefs` box.
 */
class NavTabsBindingImpl(
    private val prefs: NavPrefs = sl.getOrNull<NavPrefs>() ?: NavPrefs(),
) : NavTabsBinding {

    override val allTabs: List<String> = DockTab.entries.map { it.wireName }
    override val minTabs: Int = NavPrefs.MIN_TABS
    override val maxTabs: Int = NavPrefs.MAX_TABS
    override val defaultGlassTint: Float = NavPrefs.DEFAULT_GLASS_TINT.toFloat()
    override val defaultPremiumQuality: Boolean =
        NavPrefs.DEFAULT_GLASS_QUALITY == GlassQuality.PREMIUM
    override val isDefault: Boolean
        get() = prefs.isDefault

    /** The content-mode switcher always sits in the phone dock. */
    override val hasSwitcher: Boolean = true

    override fun snapshot(): NavSnapshot = NavSnapshot(
        tabs = prefs.tabs.map { it.wireName },
        startTab = prefs.startTab.wireName,
        keepDockExpanded = prefs.keepDockExpanded,
        liquidStyle = prefs.style == NavBarStyle.LIQUID,
        glassTint = prefs.glassTint.toFloat(),
        premiumQuality = prefs.glassQuality == GlassQuality.PREMIUM,
        glassBlurEnabled = prefs.glassBlurEnabled,
        glassVisibility = prefs.glassVisibility.toFloat(),
    )

    override fun isPinned(tab: String): Boolean = tab.toDockTab()?.isPinned == true

    @Composable
    override fun tabLabel(tab: String): String =
        tab.toDockTab()?.localizedLabel() ?: tab

    @Composable
    override fun TabIcon(tab: String, filled: Boolean, tint: Color, size: Dp) {
        val dockTab = tab.toDockTab()
        // Mirror RootShell: custom glyphs for home / my list / search.
        val glyph = dockTab?.let { dockGlyphFor(it) }
        if (glyph != null) {
            DockIcon(glyph = glyph, color = tint, filled = filled, size = size)
            return
        }
        val vector = when (dockTab) {
            DockTab.HOME -> if (filled) Icons.Rounded.Home else Icons.Outlined.Home
            DockTab.MY_LIST ->
                if (filled) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder
            DockTab.PROFILE ->
                if (filled) Icons.Rounded.Person else Icons.Outlined.PersonOutline
            DockTab.DOWNLOADS ->
                if (filled) Icons.Rounded.Download else Icons.Outlined.Download
            DockTab.HISTORY -> if (filled) Icons.Rounded.History else Icons.Outlined.History
            DockTab.SEARCH -> if (filled) Icons.Rounded.Search else Icons.Outlined.Search
            DockTab.SOURCES -> if (filled) Icons.Rounded.Explore else Icons.Outlined.Explore
            null -> Icons.Outlined.Home
        }
        Icon(
            imageVector = vector,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size),
        )
    }

    @Composable
    override fun switcherIcon(): ImageVector = Icons.Rounded.Menu

    override suspend fun setTabs(tabs: List<String>) {
        prefs.setTabs(tabs.mapNotNull { it.toDockTab() })
    }

    override suspend fun setStartTab(tab: String) {
        tab.toDockTab()?.let { prefs.setStartTab(it) }
    }

    override suspend fun setKeepDockExpanded(value: Boolean) {
        prefs.setKeepDockExpanded(value)
    }

    override suspend fun setLiquidStyle(value: Boolean) {
        prefs.setStyle(if (value) NavBarStyle.LIQUID else NavBarStyle.DOCK)
    }

    override suspend fun setGlassTint(value: Float) {
        prefs.setGlassTint(value.toDouble())
    }

    override suspend fun setPremiumQuality(value: Boolean) {
        prefs.setGlassQuality(if (value) GlassQuality.PREMIUM else GlassQuality.STANDARD)
    }

    override suspend fun setGlassBlurEnabled(value: Boolean) {
        prefs.setGlassBlurEnabled(value)
    }

    override suspend fun setGlassVisibility(value: Float) {
        prefs.setGlassVisibility(value.toDouble())
    }

    override suspend fun reset() {
        prefs.reset()
    }

    private fun String.toDockTab(): DockTab? =
        DockTab.entries.firstOrNull { it.wireName == this }
}
