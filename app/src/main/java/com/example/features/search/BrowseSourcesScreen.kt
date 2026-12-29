/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/browse_sources_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/** [SourceListKind] and [ContentMode] both split streaming/manga/novel. */
fun contentModeOf(kind: SourceListKind): ContentMode = when (kind) {
    SourceListKind.STREAMING -> ContentMode.ANIME
    SourceListKind.MANGA -> ContentMode.MANGA
    SourceListKind.NOVEL -> ContentMode.NOVEL
}

/**
 * Entry point for browsing installed sources without disturbing Home's
 * active source, reached from Home's header action while Z Mode is on —
 * picking a source opens that source's own catalogue ([BrowseSourceScreen]).
 *
 * Kind tabs (Streaming / Manga / Novel) narrow [BrowseSourcesList] to one
 * bucket group; the field above them filters by source name within
 * whichever tab is selected. The search action in the app bar is a
 * different thing entirely — it's content search fanned out across every
 * installed source ([onSearchAll], with the tab's mode as forceMode).
 */
@Composable
fun BrowseSourcesScreen(
    onBrowse: (sourceId: String, name: String) -> Unit,
    onBack: () -> Unit,
    onOpenProviders: () -> Unit = {},
    onSearchAll: (ContentMode) -> Unit = {},
) {
    val l10n = appStrings()
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(SourceListKind.STREAMING) }
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = l10n.back,
                    tint = AppColors.textPrimary,
                )
            }
            Text(
                text = l10n.sources,
                style = AppText.headline.copy(
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onOpenProviders) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = l10n.providers,
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = { onSearchAll(contentModeOf(kind)) }) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = l10n.search,
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        // Name filter within the selected tab.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(AppColors.surface)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = l10n.findASource,
                        style = AppText.body.copy(color = AppColors.textTertiary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = AppText.body.copy(color = AppColors.textPrimary),
                    cursorBrush = SolidColor(AppColors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { query = "" }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = l10n.clear,
                        tint = AppColors.textTertiary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            // TODO(l10n): plain "Streaming"/"Manga"/"Novel" tab labels have no
            // appStrings fields yet; literal fallbacks (Dart tab labels).
            val tabs = listOf(
                SourceListKind.STREAMING to "Streaming",
                SourceListKind.MANGA to "Manga",
                SourceListKind.NOVEL to "Novel",
            )
            for ((tabKind, label) in tabs) {
                SearchFilterChip(
                    label = label,
                    selected = kind == tabKind,
                    onClick = { kind = tabKind },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }

        BrowseSourcesList(
            onBrowse = onBrowse,
            query = query,
            kind = kind,
            modifier = Modifier.weight(1f),
        )
    }
}
