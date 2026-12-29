/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/series_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.models.MediaItem
import com.example.core.playback.SeriesGroupStore
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesSheetDialog(
    item: MediaItem,
    onDismiss: () -> Unit,
    store: SeriesGroupStore? = sl.getOrNull<SeriesGroupStore>(),
) {
    if (store == null) return
    val titleKey = "${item.sourceId}::${item.id}"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        SeriesSheetContent(
            titleKey = titleKey,
            store = store,
            onDismiss = onDismiss,
        )
    }
}

@Composable
fun SeriesSheetContent(
    titleKey: String,
    store: SeriesGroupStore,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val rev by store.revision.collectAsState()
    val groups = remember(rev) { store.all() }
    val currentGroupId = remember(rev, titleKey) { store.groupOf(titleKey)?.id }
    var newGroupText by remember { mutableStateOf("") }

    fun createAndAssign() {
        val made = store.create(newGroupText) ?: return
        store.addMember(made.id, titleKey)
        onDismiss()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        Text(
            text = l10n.addToSeries,
            style = AppText.title,
            modifier = Modifier.padding(start = 20.dp, top = 6.dp, end = 20.dp, bottom = 6.dp),
        )
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
        ) {
            item(key = "__no_series__") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (currentGroupId != null) {
                                store.removeMember(currentGroupId, titleKey)
                            }
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("series_none_option"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = currentGroupId == null,
                        onClick = {
                            if (currentGroupId != null) {
                                store.removeMember(currentGroupId, titleKey)
                            }
                            onDismiss()
                        },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = l10n.noSeries,
                        style = AppText.body.copy(color = AppColors.textSecondary),
                    )
                }
            }
            items(groups, key = { it.id }) { group ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            store.addMember(group.id, titleKey)
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("series_option_${group.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = currentGroupId == group.id,
                        onClick = {
                            store.addMember(group.id, titleKey)
                            onDismiss()
                        },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = group.title,
                        style = AppText.body.copy(color = AppColors.textPrimary),
                    )
                }
            }
        }
        TextField(
            value = newGroupText,
            onValueChange = { newGroupText = it },
            placeholder = {
                Text(
                    text = l10n.newSeries,
                    style = AppText.body.copy(color = AppColors.textSecondary),
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            trailingIcon = {
                IconButton(
                    onClick = ::createAndAssign,
                    modifier = Modifier.testTag("series_create_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = l10n.newSeries,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            singleLine = true,
            textStyle = AppText.body.copy(color = AppColors.textPrimary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { createAndAssign() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = AppColors.surface2,
                unfocusedContainerColor = AppColors.surface2,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.surface2)
                .testTag("series_new_input"),
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
}
