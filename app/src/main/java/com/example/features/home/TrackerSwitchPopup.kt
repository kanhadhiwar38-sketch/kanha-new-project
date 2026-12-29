/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/tracker_switch_popup.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.Tracker
import java.util.Locale

/**
 * Floating list switcher dialog for choosing between Zangetsu List and connected trackers.
 */
@Composable
fun TrackerSwitchPopup(
    current: Tracker?,
    trackers: List<Tracker>,
    onPick: (Tracker?) -> Unit,
    onDismiss: () -> Unit,
    ownAvatarUrl: String? = null,
    ownName: String? = null,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onDismiss)
                .padding(start = 16.dp, top = 72.dp, end = 16.dp, bottom = 16.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Surface(
                color = AppColors.surface,
                shadowElevation = 8.dp,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, AppColors.hairline),
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .heightIn(max = 460.dp)
                    .clickable(enabled = false) {}
                    .testTag("tracker_switch_popup"),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Choose list",
                        style = AppText.body.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 14.dp),
                    )
                    HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    ) {
                        TrackerSwitchRow(
                            tracker = null,
                            label = "Zangetsu List",
                            selected = current == null,
                            avatar = ownAvatarUrl,
                            name = ownName,
                            onTap = {
                                onPick(null)
                                onDismiss()
                            },
                        )
                        for (t in trackers) {
                            TrackerSwitchRow(
                                tracker = t,
                                label = t.displayName,
                                selected = current === t,
                                avatar = t.viewerAvatar,
                                name = t.viewerName,
                                onTap = {
                                    onPick(t)
                                    onDismiss()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackerSwitchRow(
    tracker: Tracker?,
    label: String,
    selected: Boolean,
    avatar: String?,
    name: String?,
    onTap: () -> Unit,
) {
    val l10n = appStrings()
    val subtitle = when {
        !name.isNullOrBlank() -> name
        tracker == null -> l10n.yourSavedTitles
        else -> "Connected account"
    }
    val letterSource = if (!name.isNullOrBlank()) name.trim() else label
    val letter = (letterSource.firstOrNull()?.uppercaseChar() ?: '?').toString()
    val rowShape = RoundedCornerShape(16.dp)

    val fallback: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = letter,
                style = AppText.body.copy(fontWeight = FontWeight.Bold),
            )
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .padding(vertical = 2.dp)
            .semantics { this.selected = selected }
            .clip(rowShape)
            .background(if (selected) AppColors.accent.copy(alpha = 0.10f) else Color.Transparent, rowShape)
            .border(
                width = 1.dp,
                color = if (selected) AppColors.accent.copy(alpha = 0.25f) else Color.Transparent,
                shape = rowShape,
            )
            .clickable(onClick = onTap)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("tracker_switch_row_${label.lowercase(Locale.ROOT)}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape),
        ) {
            if (!avatar.isNullOrEmpty()) {
                SubcomposeAsyncImage(
                    model = avatar,
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    loading = { fallback() },
                    error = { fallback() },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                fallback()
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.body.copy(fontWeight = FontWeight.SemiBold),
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = AppText.caption.copy(color = AppColors.textTertiary),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Outlined.Circle,
            contentDescription = null,
            tint = if (selected) AppColors.accent else AppColors.textTertiary,
            modifier = Modifier.size(20.dp),
        )
    }
}
