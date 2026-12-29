/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/settings/cubit/settings_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 */
package com.example.features.settings

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * [query] is the search text (top level only); [openSection] is the section
 * whose sub-page is showing, or null for the top-level category list.
 */
data class SettingsState(
    val query: String = "",
    val openSection: String? = null,
)

/** Navigation + filter state for the settings screen's drill-down. */
class SettingsCubit : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val stateFlow: StateFlow<SettingsState> = _state.asStateFlow()
    val state: SettingsState get() = _state.value

    /** Update the search text (stays at the top level). */
    fun setQuery(q: String) = _state.update { it.copy(query = q) }

    /** Drill into a section's sub-page. */
    fun open(section: String) = _state.update { it.copy(openSection = section) }

    /** Back out of a section to the top-level category list. */
    fun back() = _state.update { it.copy(openSection = null) }
}
