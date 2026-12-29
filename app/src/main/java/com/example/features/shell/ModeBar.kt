/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/shell/mode_bar.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.AppStrings
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.FakeFrost
import com.example.core.ui.TabletColumn
import com.example.core.zmode.StreamKind

data class ModeChoice(
    val labelProvider: (AppStrings) -> String,
    val icon: ImageVector,
    val mode: ContentMode,
    val kind: StreamKind,
)

val modeChoices: List<ModeChoice> = listOf(
    ModeChoice(
        labelProvider = { it.modeAnime },
        icon = Icons.Outlined.PlayCircle,
        mode = ContentMode.ANIME,
        kind = StreamKind.ANIME,
    ),
    ModeChoice(
        labelProvider = { it.modeMovieTv },
        icon = Icons.Outlined.Movie,
        mode = ContentMode.ANIME,
        kind = StreamKind.MOVIE,
    ),
    ModeChoice(
        labelProvider = { it.modeManga },
        icon = Icons.Outlined.AutoStories,
        mode = ContentMode.MANGA,
        kind = StreamKind.ANIME,
    ),
    ModeChoice(
        labelProvider = { it.modeNovel },
        icon = Icons.Outlined.MenuBook,
        mode = ContentMode.NOVEL,
        kind = StreamKind.ANIME,
    ),
)

fun iconForMode(mode: ContentMode, kind: StreamKind): ImageVector =
    modeChoices.firstOrNull {
        it.mode == mode && (mode != ContentMode.ANIME || it.kind == kind)
    }?.icon ?: Icons.Outlined.PlayCircle

@Composable
fun ModeBar(
    open: Boolean,
    currentMode: ContentMode,
    currentKind: StreamKind,
    onPicked: (ContentMode, StreamKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { (it * 0.35f).toInt() },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { (it * 0.35f).toInt() },
        modifier = modifier,
    ) {
        TabletColumn(maxWidth = 552.dp) {
            FakeFrost(
                shape = RoundedCornerShape(20.dp),
                opacity = 0.55f,
                padding = PaddingValues(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    modeChoices.forEach { choice ->
                        val selected = choice.mode == currentMode &&
                            (choice.mode != ContentMode.ANIME || choice.kind == currentKind)
                        val color = if (selected) AppColors.accent else AppColors.textSecondary
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) AppColors.accent.copy(alpha = 0.12f)
                                    else Color.Transparent,
                                )
                                .clickable { onPicked(choice.mode, choice.kind) }
                                .padding(vertical = 6.dp)
                                .testTag("mode_choice_${choice.mode.name}_${choice.kind.name}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = choice.icon,
                                contentDescription = choice.labelProvider(l10n),
                                tint = color,
                                modifier = Modifier.size(19.dp),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = choice.labelProvider(l10n),
                                style = AppText.caption.copy(
                                    color = color,
                                    fontSize = 11.sp,
                                    lineHeight = 12.sp,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ModeFab(
    open: Boolean,
    icon: ImageVector = Icons.Rounded.Add,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val corner by animateDpAsState(
        targetValue = if (open) 25.dp else 17.dp,
        animationSpec = tween(220),
        label = "mode_fab_corner",
    )
    val rotation by animateFloatAsState(
        targetValue = if (open) 45f else 0f,
        animationSpec = tween(220),
        label = "mode_fab_rotation",
    )

    Box(
        modifier = modifier
            .size(50.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(corner),
                ambientColor = AppColors.accent.copy(alpha = 0.35f),
                spotColor = AppColors.accent.copy(alpha = 0.35f),
            )
            .clip(RoundedCornerShape(corner))
            .background(AppColors.accent)
            .clickable(onClick = onTap)
            .testTag("mode_fab"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (open) Icons.Rounded.Add else icon,
            contentDescription = l10n.modeAnime,
            tint = Color.White,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer { rotationZ = rotation },
        )
    }
}
