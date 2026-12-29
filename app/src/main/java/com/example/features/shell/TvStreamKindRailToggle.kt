/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/shell/tv_mode_page.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.zmode.StreamKind
import com.example.core.zmode.ZModePrefs
import kotlinx.coroutines.launch

@Composable
fun TvStreamKindRailToggle(
    navOpen: Boolean,
    iconSlotWidth: Dp,
    onToggle: suspend (StreamKind) -> Unit,
    focusRequester: FocusRequester = remember { FocusRequester() },
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val revision by ZModePrefs.revision.collectAsState()
    val isAnime = remember(revision) { ZModePrefs.streamKind == StreamKind.ANIME }
    val icon = if (isAnime) Icons.Rounded.PlayCircle else Icons.Rounded.Movie
    val activeLabel = if (isAnime) l10n.modeAnime else l10n.modeMovieTv
    val scope = rememberCoroutineScope()

    TvFocusable(
        variant = TvFocusVariant.PILL,
        semanticLabel = activeLabel,
        waitForKeyUp = true,
        focusRequester = focusRequester,
        onTap = {
            val next = if (isAnime) StreamKind.MOVIE else StreamKind.ANIME
            scope.launch { onToggle(next) }
        },
        modifier = modifier.testTag("tv_stream_kind_toggle"),
    ) { focused ->
        val activeFg = if (focused) Color.Black else AppColors.textPrimary
        val inactiveFg = if (focused) Color.Black.copy(alpha = 0.45f) else AppColors.textTertiary
        val iconColor = if (focused) Color.Black else AppColors.accent

        Row(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.width(iconSlotWidth),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = activeLabel,
                    tint = iconColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (navOpen) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = l10n.modeAnime,
                        color = if (isAnime) activeFg else inactiveFg,
                        fontSize = 15.sp,
                        fontWeight = if (isAnime) FontWeight.Bold else FontWeight.Medium,
                    )
                    Text(
                        text = "|",
                        color = if (focused) Color(0x61000000) else AppColors.textTertiary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Text(
                        text = l10n.modeMovieTv,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (isAnime) inactiveFg else activeFg,
                        fontSize = 15.sp,
                        fontWeight = if (isAnime) FontWeight.Medium else FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(12.dp))
            }
        }
    }
}
