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
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 */
package com.example.features.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SettingsCard
import com.example.core.ui.SettingsPresentationHelper
import com.example.core.ui.SettingsSearchReveal
import com.example.core.ui.SettingsSectionLabel
import com.example.core.ui.SettingsTile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class NavSnapshot(
    val tabs: List<String>,
    val startTab: String,
    val keepDockExpanded: Boolean,
    val liquidStyle: Boolean,
    val glassTint: Float,
    val premiumQuality: Boolean,
    val glassBlurEnabled: Boolean,
    val glassVisibility: Float,
)

/** Everything the screen needs from nav prefs and the shell. Tabs are ids. */
interface NavTabsBinding {
    val allTabs: List<String>
    val minTabs: Int
    val maxTabs: Int
    val defaultGlassTint: Float
    val defaultPremiumQuality: Boolean
    val isDefault: Boolean
    val hasSwitcher: Boolean

    fun snapshot(): NavSnapshot
    fun isPinned(tab: String): Boolean

    @Composable
    fun tabLabel(tab: String): String

    @Composable
    fun TabIcon(tab: String, filled: Boolean, tint: Color, size: Dp)

    @Composable
    fun switcherIcon(): ImageVector

    suspend fun setTabs(tabs: List<String>)
    suspend fun setStartTab(tab: String)
    suspend fun setKeepDockExpanded(value: Boolean)
    suspend fun setLiquidStyle(value: Boolean)
    suspend fun setGlassTint(value: Float)
    suspend fun setPremiumQuality(value: Boolean)
    suspend fun setGlassBlurEnabled(value: Boolean)
    suspend fun setGlassVisibility(value: Float)
    suspend fun reset()
}

@Composable
fun NavTabsScreen(binding: NavTabsBinding, onBack: (() -> Unit)? = null) {
    var state by remember { mutableStateOf(binding.snapshot()) }
    var isDefault by remember { mutableStateOf(binding.isDefault) }
    val scope = rememberCoroutineScope()

    fun save(block: suspend () -> Unit) {
        scope.launch {
            // Finish the write even if the screen is closed.
            withContext(NonCancellable) { block() }
            isDefault = binding.isDefault
        }
    }

    val shown = state.tabs
    val hidden = binding.allTabs.filter { it !in shown }
    val canRemove = shown.size > binding.minTabs
    val canAdd = shown.size < binding.maxTabs

    fun remove(tab: String) {
        if (binding.isPinned(tab) || !canRemove) return
        val next = shown - tab
        // Dropping the landing tab moves the start tab, visibly.
        val start = if (state.startTab == tab) next.first() else state.startTab
        val startChanged = start != state.startTab
        state = state.copy(tabs = next, startTab = start)
        save {
            binding.setTabs(next)
            if (startChanged) binding.setStartTab(start)
        }
    }

    fun add(tab: String) {
        if (!canAdd) return
        // Before the pinned tab, so it stays at the end.
        val pinnedAt = shown.indexOfFirst { binding.isPinned(it) }
        val next = shown.toMutableList().apply {
            add(if (pinnedAt < 0) size else pinnedAt, tab)
        }
        state = state.copy(tabs = next)
        save { binding.setTabs(next) }
    }

    SettingsScaffold(
        title = stringResource(R.string.navigation_bar),
        backgroundColor = AppColors.bg,
        onBack = onBack,
        textActions = {
            val accent =
                SettingsPresentationHelper.accent(MaterialTheme.colorScheme.background)
            TextButton(
                enabled = !isDefault,
                onClick = {
                    scope.launch {
                        binding.reset()
                        state = binding.snapshot()
                        isDefault = binding.isDefault
                    }
                },
            ) {
                Text(
                    stringResource(R.string.reset),
                    style = AppText.button.copy(
                        color = if (isDefault) SettingsPresentationHelper.chevronColor() else accent,
                    ),
                )
            }
        },
    ) { padding ->
        val liquid = state.liquidStyle
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(top = 8.dp, bottom = 32.dp),
        ) {
            NavPreview(binding, state)
            Spacer(Modifier.height(8.dp))
            SettingsSectionLabel(
                label = stringResource(R.string.settings_navigation_style),
                first = true,
                searchId = "settingsNavigationStyle",
            )
            SettingsCard(
                children = buildList<@Composable () -> Unit> {
                    listOf(false, true).forEach { isLiquid ->
                        add {
                            val selected = liquid == isLiquid
                            SettingsTile(
                                icon = if (isLiquid) Icons.Rounded.BlurOn else Icons.Rounded.Dock,
                                iconAccent = selected,
                                title = stringResource(
                                    if (isLiquid) R.string.liquid_glass else R.string.nav_style_dock,
                                ),
                                trailing = { RadioMark(selected) },
                                onClick = {
                                    state = state.copy(liquidStyle = isLiquid)
                                    save { binding.setLiquidStyle(isLiquid) }
                                },
                            )
                        }
                    }
                    if (liquid) {
                        add {
                            SettingsSearchReveal(
                                title = stringResource(R.string.settings_glass_tint),
                                id = "settingsGlassTint",
                            ) { _ ->
                                GlassTintControl(
                                    value = state.glassTint,
                                    default = binding.defaultGlassTint,
                                    onChange = { state = state.copy(glassTint = it) },
                                    onDone = { save { binding.setGlassTint(state.glassTint) } },
                                    onReset = {
                                        val value = binding.defaultGlassTint
                                        state = state.copy(glassTint = value)
                                        save { binding.setGlassTint(value) }
                                    },
                                )
                            }
                        }
                    }
                },
            )
            if (liquid) {
                SettingsSectionLabel(
                    label = stringResource(R.string.settings_glass_quality),
                    searchId = "settingsGlassQuality",
                )
                SettingsCard(
                    children = buildList<@Composable () -> Unit> {
                        listOf(true, false).forEach { premium ->
                            add {
                                val selected = state.premiumQuality == premium
                                SettingsTile(
                                    icon = if (premium) Icons.Rounded.AutoAwesome else Icons.Rounded.Speed,
                                    iconAccent = selected,
                                    title = stringResource(
                                        if (premium) R.string.glass_premium else R.string.glass_standard,
                                    ),
                                    subtitle = stringResource(
                                        if (premium) R.string.glass_premium_desc else R.string.glass_standard_desc,
                                    ),
                                    trailing = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (premium == binding.defaultPremiumQuality) {
                                                Text(
                                                    stringResource(R.string.default_label),
                                                    style = AppText.caption.copy(
                                                        color = SettingsPresentationHelper
                                                            .subtitleColor(),
                                                    ),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            RadioMark(selected)
                                        }
                                    },
                                    onClick = {
                                        state = state.copy(premiumQuality = premium)
                                        save { binding.setPremiumQuality(premium) }
                                    },
                                )
                            }
                        }
                        add {
                            val blur = state.glassBlurEnabled
                            fun setBlur(value: Boolean) {
                                state = state.copy(glassBlurEnabled = value)
                                save { binding.setGlassBlurEnabled(value) }
                            }
                            SettingsTile(
                                icon = Icons.Rounded.BlurOn,
                                searchId = "settingsGlassBlur",
                                title = stringResource(R.string.settings_glass_blur),
                                subtitle = stringResource(R.string.glass_blur_desc),
                                onClick = { setBlur(!blur) },
                                trailing = { NavSwitch(blur, ::setBlur) },
                            )
                        }
                        add {
                            SettingsSearchReveal(
                                title = stringResource(R.string.settings_nav_visibility),
                                id = "settingsNavVisibility",
                            ) { _ ->
                                GlassVisibilityControl(
                                    value = state.glassVisibility,
                                    onChange = { state = state.copy(glassVisibility = it) },
                                    onDone = {
                                        save {
                                            binding.setGlassVisibility(state.glassVisibility)
                                        }
                                    },
                                )
                            }
                        }
                    },
                )
            }
            SettingsSectionLabel(
                label = stringResource(R.string.nav_tabs_on_bar, shown.size, binding.maxTabs),
            )
            SettingsCard(
                children = buildList<@Composable () -> Unit> {
                    add {
                        ReorderableTabs(
                            binding = binding,
                            tabs = shown,
                            canRemove = canRemove,
                            onReorder = { state = state.copy(tabs = it) },
                            onDrop = {
                                val order = state.tabs
                                save { binding.setTabs(order) }
                            },
                            onRemove = ::remove,
                        )
                    }
                    if (binding.hasSwitcher) add { SwitcherRow(binding) }
                },
            )
            SettingsSectionLabel(
                label = stringResource(
                    if (liquid) R.string.nav_behaviour else R.string.nav_dock_behavior,
                ),
            )
            SettingsCard(
                children = listOf<@Composable () -> Unit>(
                    {
                        val expanded = state.keepDockExpanded
                        fun setExpanded(value: Boolean) {
                            state = state.copy(keepDockExpanded = value)
                            save { binding.setKeepDockExpanded(value) }
                        }
                        SettingsTile(
                            icon = Icons.Rounded.UnfoldMore,
                            searchId = "keepDockExpanded",
                            title = stringResource(
                                if (liquid) R.string.keep_nav_expanded else R.string.keep_dock_expanded,
                            ),
                            subtitle = stringResource(
                                if (liquid) R.string.keep_nav_expanded_desc else R.string.keep_dock_expanded_subtitle,
                            ),
                            onClick = { setExpanded(!expanded) },
                            trailing = { NavSwitch(expanded, ::setExpanded) },
                        )
                    },
                ),
            )
            SettingsSectionLabel(
                label = stringResource(R.string.nav_tabs_opens_on),
                searchId = "navTabsOpensOn",
            )
            SettingsCard(
                children = shown.map<String, @Composable () -> Unit> { tab ->
                    {
                        StartRow(binding, tab, chosen = tab == state.startTab) {
                            state = state.copy(startTab = tab)
                            save { binding.setStartTab(tab) }
                        }
                    }
                },
            )
            SettingsSectionLabel(label = stringResource(R.string.nav_tabs_not_shown))
            SettingsCard(
                children = if (hidden.isEmpty()) {
                    listOf<@Composable () -> Unit>(
                        {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    stringResource(R.string.nav_tabs_every_tab_on_bar),
                                    style = AppText.caption.copy(
                                        color = SettingsPresentationHelper.subtitleColor(),
                                    ),
                                )
                            }
                        },
                    )
                } else {
                    hidden.map<String, @Composable () -> Unit> { tab ->
                        {
                            TabRow(binding, tab, onBar = false, enabled = canAdd) { add(tab) }
                        }
                    }
                },
            )
            Text(
                stringResource(R.string.nav_tabs_help, binding.minTabs, binding.maxTabs),
                style = AppText.caption.copy(
                    color = SettingsPresentationHelper.subtitleColor(),
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                ),
                modifier = Modifier.padding(start = 20.dp, top = 14.dp, end = 20.dp),
            )
        }
    }
}

@Composable
private fun RadioMark(selected: Boolean) {
    Icon(
        if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (selected) {
            SettingsPresentationHelper.accent(SettingsPresentationHelper.cardColor())
        } else {
            SettingsPresentationHelper.chevronColor()
        },
    )
}

@Composable
private fun NavSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        // On TV the row is the only D-pad stop.
        onCheckedChange = if (useMobileSettings) onChange else null,
        colors = SettingsControlDefaults.switchColors(),
    )
}
