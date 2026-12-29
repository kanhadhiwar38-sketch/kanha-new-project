/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_update.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import com.example.core.provider.AniyomiUpdateRef

/**
 * One available update for an installed Aniyomi extension package.
 */
data class AniyomiUpdate(
    override val pkg: String,
    val name: String,
    val installedCode: Int,
    val availableCode: Int,
    val availableVersion: String,
    val entry: AniyomiRepoEntry,
) : AniyomiUpdateRef
