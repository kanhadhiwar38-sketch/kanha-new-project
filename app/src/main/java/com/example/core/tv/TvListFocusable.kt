/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_list_focusable.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester

/**
 * List-row variant of [TvFocusable]: skips scale-up and uses [TvFocusVariant.ROW]
 * accent wash as a foreground overlay so dense list rows stay aligned.
 */
@Composable
fun TvListFocusable(
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    waitForKeyUp: Boolean = false,
    autofocus: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
    semanticLabel: String? = null,
    variant: TvFocusVariant = TvFocusVariant.ROW,
    testTag: String? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    TvFocusable(
        onTap = onTap,
        modifier = modifier,
        onLongPress = onLongPress,
        waitForKeyUp = waitForKeyUp,
        autofocus = autofocus,
        scale = 1.0f,
        focusRequester = focusRequester,
        semanticLabel = semanticLabel,
        variant = variant,
        testTag = testTag,
        content = content,
    )
}
