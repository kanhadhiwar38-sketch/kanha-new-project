/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/episode_unavailable_dialog.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.models.Episode
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable

/**
 * Shown when the catalogue lists an episode that the ONE matched source does
 * not have. Invokes [onCheckOtherSources] when the viewer wants every other
 * installed source checked anyway.
 */
@Composable
fun EpisodeUnavailableDialog(
    episode: Episode,
    reading: Boolean = false,
    onCheckOtherSources: () -> Unit,
    onDismiss: () -> Unit,
) {
    val what = if (reading) "chapter" else "episode"
    val n = episode.number?.toInt()
    val reason = episode.unavailable ?: "Not available"
    val message = if (n == null) {
        "Only one source has been checked for this $what. The rest can be searched now if you want."
    } else {
        "Only one source has been checked for $what $n. The rest can be searched now if you want."
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = AppColors.surface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("episode_unavailable_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(start = 24.dp, top = 28.dp, end = 24.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(AppColors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HourglassEmpty,
                        contentDescription = null,
                        tint = AppColors.accent,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = reason,
                    style = AppText.headline,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = message,
                    style = AppText.caption,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(22.dp))
                DeadEndButton(
                    icon = Icons.Rounded.TravelExplore,
                    label = "Check other sources",
                    filled = true,
                    testTag = "episode_unavailable_check_sources",
                    onTap = onCheckOtherSources,
                )
                Spacer(modifier = Modifier.height(10.dp))
                DeadEndButton(
                    icon = Icons.Rounded.Close,
                    label = "Not now",
                    filled = false,
                    testTag = "episode_unavailable_dismiss",
                    onTap = onDismiss,
                )
            }
        }
    }
}

/**
 * Shown when the player resolved everything it could and NOTHING ever played.
 */
@Composable
fun PlaybackDeadEndDialog(
    message: String,
    onTryAgain: () -> Unit,
    onGoBack: () -> Unit,
) {
    val lines = message.split('\n')
    val headline = lines.firstOrNull().orEmpty()
    val detail = lines.drop(1).joinToString("\n")

    Dialog(onDismissRequest = onGoBack) {
        Surface(
            color = AppColors.surface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("playback_dead_end_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(start = 24.dp, top = 28.dp, end = 24.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(AppColors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = AppColors.accent,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = headline,
                    style = AppText.headline,
                    textAlign = TextAlign.Center,
                )
                if (detail.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = detail,
                        style = AppText.caption,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.height(22.dp))
                DeadEndButton(
                    icon = Icons.Rounded.Refresh,
                    label = "Try again",
                    filled = true,
                    testTag = "playback_dead_end_retry",
                    onTap = onTryAgain,
                )
                Spacer(modifier = Modifier.height(10.dp))
                DeadEndButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    label = "Go back",
                    filled = false,
                    testTag = "playback_dead_end_back",
                    onTap = onGoBack,
                )
            }
        }
    }
}

@Composable
private fun DeadEndButton(
    icon: ImageVector,
    label: String,
    filled: Boolean,
    testTag: String,
    onTap: () -> Unit,
) {
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    val fg = if (filled) Color.Black else AppColors.accent
    val bg = if (filled) AppColors.accent else AppColors.accentSoft

    val body: @Composable (Boolean) -> Unit = { focused ->
        val contentFg = if (isTv && focused) Color.Black else fg
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 15.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentFg,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                style = AppText.headline.copy(color = contentFg, fontSize = 16.sp),
            )
        }
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(30.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (isTv) {
            TvFocusable(
                onTap = onTap,
                variant = TvFocusVariant.PILL,
                scale = 1.0f,
                autofocus = filled,
                semanticLabel = label,
                testTag = testTag,
                modifier = Modifier.fillMaxWidth(),
            ) { focused ->
                body(focused)
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag(testTag)
                    .clickable(onClick = onTap),
            ) {
                body(false)
            }
        }
    }
}
