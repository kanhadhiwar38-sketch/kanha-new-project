/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/search/mangayomi_filter_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText

/**
 * Mangayomi per-source filter sheet. [filters] is the extension's filter
 * schema as decoded JSON maps (`name`, `type_name`, `state`, `values`);
 * edits happen on a deep copy and are only handed back through [onApply],
 * exactly like Dart's `showMangayomiFilterSheet` future. Dismissing without
 * Apply discards them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangayomiFilterSheet(
    filters: List<Map<String, Any?>>,
    onDismiss: () -> Unit,
    onApply: (List<Map<String, Any?>>) -> Unit,
) {
    val l10n = appStrings()
    val selected = remember(filters) {
        @Suppress("UNCHECKED_CAST")
        deepCopyValue(filters) as MutableList<MutableMap<String, Any?>>
    }
    // Bump to recompose after mutating the working copy in place.
    var revision by remember { mutableIntStateOf(0) }
    val update: () -> Unit = { revision++ }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = l10n.sourceFilters,
                    style = AppText.title.copy(fontSize = 20.sp),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onApply(selected) }) {
                    Text(
                        text = l10n.apply,
                        style = AppText.button.copy(
                            fontSize = 14.sp,
                            color = AppColors.accent,
                        ),
                    )
                }
            }
            // Read revision so in-place edits recompose the rows.
            @Suppress("UNUSED_EXPRESSION")
            revision
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .padding(bottom = 24.dp),
            ) {
                items(selected.size) { i ->
                    MangayomiFilterRow(selected[i], update)
                }
            }
        }
    }
}

private fun deepCopyValue(value: Any?): Any? = when (value) {
    is Map<*, *> -> value.entries.associateTo(LinkedHashMap()) { (k, v) ->
        k.toString() to deepCopyValue(v)
    }
    is List<*> -> value.mapTo(ArrayList()) { deepCopyValue(it) }
    else -> value
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MangayomiFilterRow(
    filter: MutableMap<String, Any?>,
    update: () -> Unit,
) {
    val l10n = appStrings()
    val name = filter["name"]?.toString() ?: ""
    when (filter["type_name"]?.toString() ?: "") {
        "SelectFilter" -> {
            val values = filter["values"] as? List<*> ?: emptyList<Any?>()
            if (values.isEmpty()) return
            val current = (filter["state"] as? Number)?.toInt()
                ?.takeIf { it in values.indices } ?: 0
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(text = name, style = AppText.body)
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    values.forEachIndexed { i, v ->
                        val label = (v as? Map<*, *>)?.get("name")?.toString() ?: "$i"
                        SearchFilterChip(
                            label = label,
                            selected = i == current,
                            onClick = {
                                filter["state"] = i
                                update()
                            },
                        )
                    }
                }
            }
        }
        "CheckBoxFilter" -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        filter["state"] = filter["state"] != true
                        update()
                    }
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = name,
                    style = AppText.body,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = filter["state"] == true,
                    onCheckedChange = { value ->
                        filter["state"] = value
                        update()
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AppColors.accent,
                    ),
                )
            }
        }
        "TriStateFilter" -> {
            val state = ((filter["state"] as? Number)?.toInt() ?: 0).coerceIn(0, 2)
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(text = name, style = AppText.body)
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Dart labels were hardcoded English here too.
                    listOf(l10n.any, "Include", "Exclude").forEachIndexed { i, label ->
                        SearchFilterChip(
                            label = label,
                            selected = i == state,
                            onClick = {
                                filter["state"] = i
                                update()
                            },
                        )
                    }
                }
            }
        }
        "TextFilter" -> {
            var text by remember(filter) {
                mutableStateOf(filter["state"]?.toString() ?: "")
            }
            OutlinedTextField(
                value = text,
                onValueChange = { value ->
                    text = value
                    filter["state"] = value
                },
                label = { Text(name) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        "GroupFilter" -> {
            val children = filter["state"] as? List<*> ?: emptyList<Any?>()
            var expanded by remember(filter) { mutableStateOf(false) }
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = name,
                        style = AppText.body,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (expanded) "▾" else "▸",
                        style = AppText.body.copy(color = AppColors.textTertiary),
                    )
                }
                if (expanded) {
                    Column(modifier = Modifier.padding(start = 16.dp)) {
                        for (child in children) {
                            @Suppress("UNCHECKED_CAST")
                            val childMap = child as? MutableMap<String, Any?>
                            if (childMap != null) {
                                MangayomiFilterRow(childMap, update)
                            }
                        }
                    }
                }
            }
        }
        "SortFilter" -> {
            val values = filter["values"] as? List<*> ?: emptyList<Any?>()
            if (values.isEmpty()) return
            @Suppress("UNCHECKED_CAST")
            val state = (filter["state"] as? MutableMap<String, Any?>)
                ?: linkedMapOf<String, Any?>("index" to 0, "ascending" to true)
                    .also { filter["state"] = it }
            val index = (state["index"] as? Number)?.toInt()
                ?.takeIf { it in values.indices } ?: 0
            Column {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(text = name, style = AppText.body)
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        values.forEachIndexed { i, v ->
                            val label = (v as? Map<*, *>)?.get("name")?.toString()
                                ?: "$i"
                            SearchFilterChip(
                                label = label,
                                selected = i == index,
                                onClick = {
                                    state["index"] = i
                                    update()
                                },
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            state["ascending"] = state["ascending"] != true
                            update()
                        }
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Ascending",
                        style = AppText.body,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state["ascending"] == true,
                        onCheckedChange = { value ->
                            state["ascending"] = value
                            update()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AppColors.accent,
                        ),
                    )
                }
            }
        }
        "HeaderFilter" -> {
            Text(
                text = name,
                style = AppText.body.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 16.dp,
                    bottom = 8.dp,
                ),
            )
        }
        "SeparatorFilter" -> {
            HorizontalDivider(color = AppColors.hairline)
        }
        else -> {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text(
                    text = name.ifEmpty { "Source filter" },
                    style = AppText.body,
                )
                Text(
                    text = "This filter type is not supported yet",
                    style = AppText.caption.copy(color = AppColors.textTertiary),
                )
            }
        }
    }
}
