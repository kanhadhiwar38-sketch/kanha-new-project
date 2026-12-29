/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/downloads/download_library_widgets.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.downloads

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.nativeCoverModel

/**
 * Entrance fade/slide for a downloads tab body (Dart: `Cue.onMount` fadeIn
 * from 0.6 + translateY from 8 over 220ms). Compose has no shared-element
 * hero here, so [DownloadArtwork]'s Dart `Hero` is not reproduced.
 */
@Composable
fun DownloadEntrance(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0.6f,
        animationSpec = tween(durationMillis = 220),
        label = "download_entrance_alpha",
    )
    val offsetY by animateFloatAsState(
        targetValue = if (shown) 0f else 8f,
        animationSpec = tween(durationMillis = 220),
        label = "download_entrance_offset",
    )
    Box(
        modifier = modifier
            .alpha(alpha)
            .offset(y = offsetY.dp),
    ) {
        content()
    }
}

/** Poster artwork with the Dart placeholder/error movie glyph. */
@Composable
fun DownloadArtwork(
    cover: String?,
    coverHeaders: Map<String, String>? = null,
    radius: Dp = 12.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .background(AppColors.surface2),
        contentAlignment = Alignment.Center,
    ) {
        if (!cover.isNullOrEmpty()) {
            AsyncImage(
                model = nativeCoverModel(cover, coverHeaders),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Movie,
                contentDescription = null,
                tint = AppColors.textTertiary,
            )
        }
    }
}

/**
 * One show in the downloads poster grid: 2:3 cover, count pill, optional
 * progress bar along the bottom edge, title, size and live status line.
 * The overflow menu carries only Delete-all, exactly like Dart.
 */
@Composable
fun DownloadLibraryPoster(
    title: String,
    cover: String?,
    coverHeaders: Map<String, String>? = null,
    countLabel: String,
    sizeLabel: String,
    status: String? = null,
    progress: Float? = null,
    isDownloading: Boolean = false,
    deleteTooltip: String,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.surface2)
                .clickable(onClick = onOpen),
        ) {
            DownloadArtwork(
                cover = cover,
                coverHeaders = coverHeaders,
                modifier = Modifier.fillMaxSize(),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(AppColors.bg.copy(alpha = 0.85f))
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = AppColors.textPrimary,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = countLabel,
                    style = AppText.caption.copy(
                        fontSize = 10.sp,
                        color = AppColors.textPrimary,
                    ),
                )
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp),
                    color = AppColors.accent,
                    trackColor = AppColors.surface2,
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = title,
                style = AppText.body.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.textPrimary,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpen),
            )
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(width = 24.dp, height = 32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = deleteTooltip,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = AppColors.surface2,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = l10n.deleteAll,
                                style = AppText.body.copy(color = AppColors.textPrimary),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = AppColors.textPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
        Text(
            text = sizeLabel,
            style = AppText.caption.copy(fontSize = 10.sp),
        )
        if (status != null) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = status,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.caption.copy(
                    fontSize = 10.sp,
                    color = if (isDownloading) AppColors.accent else AppColors.textSecondary,
                ),
            )
        }
    }
}

/** Header row of a downloaded show/chapters detail: cover, title, summary. */
@Composable
fun DownloadTitleSummary(
    title: String,
    subtitle: String,
    cover: String?,
    coverHeaders: Map<String, String>? = null,
    deleteTooltip: String,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(start = 20.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadArtwork(
            cover = cover,
            coverHeaders = coverHeaders,
            radius = 10.dp,
            modifier = Modifier.size(width = 56.dp, height = 80.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = AppText.headline.copy(fontSize = 17.sp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = AppText.caption.copy(fontSize = 11.sp),
            )
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = deleteTooltip,
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

/** Shared pill background colour helper kept for parity with Dart chips. */
internal val downloadPillScrim: Color
    get() = AppColors.bg.copy(alpha = 0.85f)
