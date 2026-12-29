/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_keys.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.ui.input.key.Key

/**
 * Keys that count as "OK"/confirm on an Android TV remote or D-pad.
 */
val tvOkKeys: Set<Key> = setOf(
    Key.DirectionCenter,
    Key.Enter,
    Key.NumPadEnter,
    Key.ButtonA,
    Key.Spacebar,
)

/** Convenience helper checking whether [key] triggers TV OK/confirm actions. */
fun Key.isTvOkKey(): Boolean = this in tvOkKeys
