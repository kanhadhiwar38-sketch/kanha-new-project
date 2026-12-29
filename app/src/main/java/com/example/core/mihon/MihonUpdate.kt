/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_update.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import com.example.core.aniyomi.AniyomiRepoEntry

/**
 * One available update for an installed Mihon manga extension package.
 */
data class MihonUpdate(
    val pkg: String,
    val name: String,
    val installedCode: Int,
    val availableCode: Int,
    val availableVersion: String,
    val entry: AniyomiRepoEntry,
)
