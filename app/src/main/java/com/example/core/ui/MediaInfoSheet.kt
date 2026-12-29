/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/media_info_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.models.MediaDetail
import com.example.core.models.MediaStatus
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Netflix-style "more info" floating sheet shown on long-press of any row item.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MediaInfoSheet(
    title: String,
    englishTitle: String? = null,
    cover: String? = null,
    headers: Map<String, String>? = null,
    typeLabel: String? = null,
    subCount: Int? = null,
    dubCount: Int? = null,
    loadDetail: suspend () -> MediaDetail?,
    inMyList: Boolean,
    onPlay: () -> Unit,
    onOpenDetail: () -> Unit,
    onToggleMyList: suspend () -> Boolean,
    onDismiss: () -> Unit,
    playLabel: String? = null,
    progressLabel: String? = null,
    progress: Float? = null,
    onRemoveFromContinue: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = 0.65f),
        dragHandle = null,
    ) {
        MediaInfoSheetBody(
            title = title,
            englishTitle = englishTitle,
            cover = cover,
            headers = headers,
            typeLabel = typeLabel,
            subCount = subCount,
            dubCount = dubCount,
            loadDetail = loadDetail,
            inMyList = inMyList,
            onPlay = onPlay,
            onOpenDetail = onOpenDetail,
            onToggleMyList = onToggleMyList,
            onDismiss = onDismiss,
            playLabel = playLabel,
            progressLabel = progressLabel,
            progress = progress,
            onRemoveFromContinue = onRemoveFromContinue,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaInfoSheetBody(
    title: String,
    englishTitle: String?,
    cover: String?,
    headers: Map<String, String>?,
    typeLabel: String?,
    subCount: Int?,
    dubCount: Int?,
    loadDetail: suspend () -> MediaDetail?,
    inMyList: Boolean,
    onPlay: () -> Unit,
    onOpenDetail: () -> Unit,
    onToggleMyList: suspend () -> Boolean,
    onDismiss: () -> Unit,
    playLabel: String?,
    progressLabel: String?,
    progress: Float?,
    onRemoveFromContinue: (() -> Unit)?,
) {
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.86f).dp
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    var inList by remember(inMyList) { mutableStateOf(inMyList) }
    var togglingList by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<MediaDetail?>(null) }
    var loadingDetail by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(title, cover) {
        loadingDetail = true
        detail = try {
            loadDetail()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } finally {
            loadingDetail = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxH)
                .clip(RoundedCornerShape(24.dp))
                .background(AppColors.surface),
        ) {
            // Hero cover + gradient + title overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
            ) {
                if (!cover.isNullOrEmpty()) {
                    SizedCachedImage(
                        imageUrl = cover,
                        contentDescription = title,
                        headers = headers,
                        contentScale = ContentScale.Crop,
                        alignment = BiasAlignment(0f, -0.25f),
                        placeholder = { Box(modifier = Modifier.fillMaxSize().background(AppColors.surface2)) },
                        error = { Box(modifier = Modifier.fillMaxSize().background(AppColors.surface2)) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().background(AppColors.surface2))
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color(0x33000000),
                                0.4f to Color.Transparent,
                                0.82f to Color(0xCC16161C),
                                1.0f to Color(0xFF16161C),
                            ),
                        ),
                )

                // Grab handle over art
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.7f)),
                )

                // Title & meta overlay
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
                ) {
                    Text(
                        text = title,
                        style = AppText.largeTitle.copy(
                            fontSize = 23.sp,
                            lineHeight = 25.sp,
                            color = Color.White,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!englishTitle.isNullOrEmpty() && englishTitle != title) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = englishTitle,
                            style = AppText.caption.copy(color = Color.White.copy(alpha = 0.7f)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    val d = detail
                    val parts = buildList {
                        if (!d?.year.isNullOrEmpty()) add(d!!.year!!)
                        if (typeLabel != null) add(typeLabel)
                        val st = d?.status?.let(::infoStatusLabel)
                        if (st != null) add(st)
                    }
                    if (parts.isNotEmpty() || (subCount ?: 0) > 0 || (dubCount ?: 0) > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (parts.isNotEmpty()) {
                                Text(
                                    text = parts.joinToString("  •  "),
                                    style = AppText.overline.copy(color = Color.White),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                            if ((subCount ?: 0) > 0) {
                                Spacer(modifier = Modifier.width(8.dp))
                                InfoMiniBadge("SUB")
                            }
                            if ((dubCount ?: 0) > 0) {
                                Spacer(modifier = Modifier.width(6.dp))
                                InfoMiniBadge("DUB")
                            }
                        }
                    }
                }
            }

            // Body: progress, genres, synopsis, credits
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 8.dp),
            ) {
                if (progress != null) {
                    if (progressLabel != null) {
                        Text(
                            text = progressLabel,
                            style = AppText.caption.copy(color = AppColors.textSecondary),
                            modifier = Modifier.padding(bottom = 7.dp),
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        trackColor = AppColors.hairline,
                        color = AppColors.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (loadingDetail) {
                    SynopsisSkeleton()
                } else {
                    val d = detail
                    val desc = d?.description?.trim()
                    val genres = d?.genres
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() && it.length <= 20 && !it.contains('.') && !it.contains('/') }
                        ?.distinct()
                        ?.take(5)
                        ?: emptyList()
                    if (genres.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            genres.forEach { InfoGenrePill(it) }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                    Text(
                        text = if (!desc.isNullOrEmpty()) desc else "No description available.",
                        style = AppText.body.copy(lineHeight = 21.sp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (d != null && d.studios.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        InfoMetaLine("Studio", d.studios.take(3).joinToString(", "))
                    }
                    if (d != null && d.cast.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        InfoMetaLine("Cast", d.cast.take(4).joinToString(", "))
                    }
                }
            }

            // Actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 18.dp),
            ) {
                val playLabelText = playLabel ?: "Play"
                val playFace: @Composable () -> Unit = {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .shadow(8.dp, RoundedCornerShape(12.dp)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = AppColors.bg,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = playLabelText,
                                style = AppText.button.copy(color = AppColors.bg),
                            )
                        }
                    }
                }

                if (isTv) {
                    TvFocusable(
                        onTap = {
                            onDismiss()
                            onPlay()
                        },
                        autofocus = true,
                        variant = TvFocusVariant.FLOAT,
                        scale = 1.04f,
                        borderRadius = 12.dp,
                        semanticLabel = playLabelText,
                        testTag = "media_info_play",
                    ) {
                        playFace()
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                onPlay()
                            }
                            .testTag("media_info_play"),
                    ) {
                        playFace()
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    InfoIconAction(
                        icon = if (inList) Icons.Rounded.Check else Icons.Rounded.Add,
                        label = "My List",
                        active = inList,
                        busy = togglingList,
                        isTv = isTv,
                        testTag = "media_info_mylist",
                        onTap = {
                            if (!togglingList) {
                                scope.launch {
                                    togglingList = true
                                    try {
                                        inList = onToggleMyList()
                                    } finally {
                                        togglingList = false
                                    }
                                }
                            }
                        },
                    )
                    InfoIconAction(
                        icon = Icons.Outlined.Info,
                        label = "Details",
                        isTv = isTv,
                        testTag = "media_info_details",
                        onTap = {
                            onDismiss()
                            onOpenDetail()
                        },
                    )
                    if (onRemoveFromContinue != null) {
                        InfoIconAction(
                            icon = Icons.Outlined.Delete,
                            label = "Remove",
                            destructive = true,
                            isTv = isTv,
                            testTag = "media_info_remove",
                            onTap = {
                                onDismiss()
                                onRemoveFromContinue()
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun infoStatusLabel(s: MediaStatus): String? = when (s) {
    MediaStatus.ONGOING -> "Ongoing"
    MediaStatus.COMPLETED -> "Completed"
    MediaStatus.HIATUS -> "Hiatus"
    MediaStatus.CANCELLED -> "Cancelled"
    MediaStatus.UNKNOWN -> null
}

@Composable
private fun InfoMiniBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(AppColors.accentSoft)
            .border(BorderStroke(1.dp, AppColors.accent.copy(alpha = 0.5f)), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = AppText.overline.copy(
                color = AppColors.accent,
                fontSize = 10.sp,
                letterSpacing = 0.6.sp,
            ),
        )
    }
}

@Composable
private fun InfoGenrePill(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .border(BorderStroke(1.dp, AppColors.hairline), RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = AppText.caption.copy(color = AppColors.textSecondary),
        )
    }
}

@Composable
private fun InfoMetaLine(label: String, value: String) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = AppColors.textTertiary)) { append("$label  ") }
            withStyle(SpanStyle(color = AppColors.textSecondary)) { append(value) }
        },
        style = AppText.caption,
    )
}

@Composable
private fun InfoIconAction(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    busy: Boolean = false,
    destructive: Boolean = false,
    isTv: Boolean,
    testTag: String,
    onTap: () -> Unit,
) {
    val accentish = active || destructive
    val iconColor = if (accentish) AppColors.accent else AppColors.textPrimary
    val chipColor = if (active) AppColors.accentSoft else AppColors.surface2
    val content: @Composable () -> Unit = {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(chipColor)
                    .then(
                        if (active) {
                            Modifier.border(BorderStroke(1.dp, AppColors.accent.copy(alpha = 0.5f)), CircleShape)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = AppColors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = iconColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = AppText.caption.copy(
                    fontSize = 12.sp,
                    color = if (accentish) AppColors.accent else AppColors.textSecondary,
                ),
            )
        }
    }

    if (isTv) {
        TvFocusable(
            onTap = onTap,
            variant = TvFocusVariant.FLOAT,
            scale = 1.08f,
            borderRadius = 10.dp,
            semanticLabel = label,
            testTag = testTag,
        ) {
            content()
        }
    } else {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(40.dp))
                .clickable(onClick = onTap)
                .testTag(testTag),
        ) {
            content()
        }
    }
}

@Composable
private fun SynopsisSkeleton() {
    @Composable
    fun bar(modifier: Modifier) {
        Box(
            modifier = modifier
                .padding(bottom = 9.dp)
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(AppColors.surface2),
        )
    }

    Column {
        Row {
            bar(Modifier.width(70.dp))
            Spacer(modifier = Modifier.width(7.dp))
            bar(Modifier.width(54.dp))
        }
        bar(Modifier.fillMaxWidth())
        bar(Modifier.fillMaxWidth())
        bar(Modifier.width(220.dp))
    }
}
