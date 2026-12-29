/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_back_button.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/**
 * A D-pad-focusable Back control placed in document flow above content so it
 * is reachable via D-pad up from the first content row.
 */
@Composable
fun TvBackButton(
    modifier: Modifier = Modifier,
    autofocus: Boolean = false,
    onPressed: (() -> Unit)? = null,
) {
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    TvFocusable(
        modifier = modifier,
        autofocus = autofocus,
        semanticLabel = "Back",
        testTag = "tv_back_button",
        onTap = {
            if (onPressed != null) {
                onPressed()
            } else {
                backDispatcher?.onBackPressed()
            }
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clearAndSetSemantics { }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = AppColors.textPrimary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Back",
                style = AppText.body.copy(color = AppColors.textPrimary),
            )
        }
    }
}

/**
 * Header row with [TvBackButton] in document flow so it is reachable with
 * D-pad up from the first content row.
 */
@Composable
fun TvBackHeader(
    modifier: Modifier = Modifier,
    title: String? = null,
    onBack: (() -> Unit)? = null,
    titleContent: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(start = 16.dp, top = 8.dp, end = 24.dp, bottom = 8.dp),
    ) {
        TvBackButton(onPressed = onBack)
        when {
            titleContent != null -> {
                Spacer(modifier = Modifier.width(16.dp))
                androidx.compose.foundation.layout.Box(modifier = Modifier.weight(1f)) {
                    titleContent()
                }
            }

            title != null -> {
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = title,
                    style = AppText.largeTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            else -> Spacer(modifier = Modifier.weight(1f))
        }
        if (trailing != null) {
            trailing()
        }
    }
}
