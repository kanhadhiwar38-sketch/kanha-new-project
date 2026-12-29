/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/shell/tv_source_picker.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.di.sl
import com.example.core.state.ActiveSourceCubit
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvListFocusable
import com.example.core.ui.SourceIconTile
import com.example.core.ui.SourcePickerRow
import com.example.core.ui.categorizedSources
import com.example.core.ui.sourceRowName

private sealed interface TvPickerRow {
    data class Header(val label: String) : TvPickerRow
    data class Source(
        val id: String,
        val label: String,
        val repo: String?,
        val icon: String?,
    ) : TvPickerRow
}

@Composable
fun TvSourcePickerDialog(
    currentId: String,
    onDismiss: () -> Unit,
    onPick: ((String) -> Unit)? = null,
    onAutoResolve: (() -> Unit)? = null,
    autoSelected: Boolean = false,
    extraMovieRows: List<SourcePickerRow> = emptyList(),
) {
    val rows = remember(currentId, extraMovieRows) {
        val buckets = categorizedSources()
        val out = mutableListOf<TvPickerRow>()
        fun addSection(header: String, sources: List<SourcePickerRow>) {
            if (sources.isEmpty()) return
            out.add(TvPickerRow.Header(header))
            for (s in sources) {
                out.add(TvPickerRow.Source(s.id, s.label, s.repo, s.icon))
            }
        }
        addSection("Anime", buckets.anime)
        addSection("Movies & Series", buckets.movies)
        addSection("Nuvio Plugins", extraMovieRows)
        addSection("NSFW", buckets.nsfw)
        if (out.isEmpty()) {
            out.add(TvPickerRow.Header("No enabled sources"))
        }
        out
    }

    val activeIndex = remember(rows, currentId) {
        rows.indexOfFirst { it is TvPickerRow.Source && it.id == currentId }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = AppColors.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .padding(horizontal = 80.dp, vertical = 48.dp)
                .width(520.dp)
                .heightIn(max = 580.dp)
                .testTag("tv_source_picker_dialog"),
        ) {
            Column {
                Text(
                    text = "Select Source",
                    style = AppText.title.copy(color = AppColors.textPrimary),
                    modifier = Modifier.padding(start = 24.dp, top = 20.dp, end = 24.dp, bottom = 12.dp),
                )
                HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)

                if (onAutoResolve != null) {
                    TvListFocusable(
                        autofocus = autoSelected,
                        semanticLabel = "Auto Resolve",
                        onTap = {
                            onAutoResolve()
                            onDismiss()
                        },
                        testTag = "tv_source_auto_resolve",
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = AppColors.accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto Resolve", style = AppText.headline)
                                Text(
                                    text = "Try every installed source until one matches",
                                    style = AppText.body.copy(
                                        fontSize = 11.5.sp,
                                        color = AppColors.textTertiary,
                                    ),
                                )
                            }
                            if (autoSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = AppColors.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = AppColors.hairline)
                }

                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    itemsIndexed(rows) { index, row ->
                        when (row) {
                            is TvPickerRow.Header -> {
                                Text(
                                    text = row.label.uppercase(),
                                    style = AppText.overline.copy(color = AppColors.textTertiary),
                                    modifier = Modifier.padding(start = 24.dp, top = 14.dp, end = 24.dp, bottom = 6.dp),
                                )
                            }
                            is TvPickerRow.Source -> {
                                val isActive = !autoSelected && row.id == currentId
                                TvListFocusable(
                                    autofocus = !autoSelected && index == activeIndex,
                                    semanticLabel = row.label,
                                    testTag = "tv_source_row_${row.id}",
                                    onTap = {
                                        if (onPick != null) {
                                            onPick(row.id)
                                        } else if (sl.isRegistered<ActiveSourceCubit>()) {
                                            sl<ActiveSourceCubit>().setSource(row.id)
                                        }
                                        onDismiss()
                                    },
                                ) { _ ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        SourceIconTile(
                                            size = 38.dp,
                                            name = sourceRowName(row.label),
                                            icon = row.icon,
                                        )
                                        Spacer(Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(row.label, style = AppText.headline)
                                            if (!row.repo.isNullOrEmpty()) {
                                                Text(
                                                    text = row.repo,
                                                    style = AppText.body.copy(
                                                        fontSize = 11.5.sp,
                                                        color = AppColors.textTertiary,
                                                    ),
                                                )
                                            }
                                        }
                                        if (isActive) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = AppColors.accent,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
