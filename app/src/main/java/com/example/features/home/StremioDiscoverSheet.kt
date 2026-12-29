/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/stremio_discover_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.stremio.StremioCatalog
import com.example.core.stremio.StremioInstallation
import com.example.core.stremio.StremioManager
import com.example.core.stremio.StremioProvider
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import java.util.Locale

data class StremioDiscoverSelection(
    val addon: StremioInstallation,
    val catalog: StremioCatalog,
    val genre: String? = null,
) {
    val key: String
        get() = "${addon.id}:${addon.revision}:${catalog.type}:${catalog.id}:${genre.orEmpty()}"
}

data class StremioDiscoverSheetResult(
    val selection: StremioDiscoverSelection? = null,
    val searchFilters: Boolean = false,
)

private data class CatalogOption(
    val addon: StremioInstallation,
    val catalog: StremioCatalog,
)

private fun stremioTypeLabel(type: String): String = when (type.lowercase(Locale.ROOT)) {
    "movie" -> "Movies"
    "series" -> "Series"
    else -> type
}

/**
 * Bottom sheet for picking an enabled Stremio addon catalogue and optional genre.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StremioDiscoverSheet(
    manager: StremioManager,
    initial: StremioDiscoverSelection? = null,
    onResult: (StremioDiscoverSheetResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val catalogs = remember(manager.revision) {
        buildList {
            for (addon in manager.enabled) {
                for (catalog in addon.catalogs) {
                    if (StremioProvider.supportsBrowseCatalog(catalog)) {
                        add(CatalogOption(addon, catalog))
                    }
                }
            }
        }
    }

    fun defaultGenreFor(index: Int, requested: String?): String? {
        val extra = catalogs.getOrNull(index)?.catalog?.extras?.firstOrNull { it.name == "genre" }
        return when {
            requested != null && extra?.options?.contains(requested) == true -> requested
            extra != null && extra.isRequired && extra.options.any { it.isNotEmpty() } ->
                extra.options.first { it.isNotEmpty() }
            else -> null
        }
    }

    val initialIdx = remember(catalogs, initial) {
        if (catalogs.isEmpty()) {
            null
        } else {
            val found = if (initial == null) {
                -1
            } else {
                catalogs.indexOfFirst {
                    it.addon.id == initial.addon.id &&
                        it.catalog.type == initial.catalog.type &&
                        it.catalog.id == initial.catalog.id
                }
            }
            if (found < 0) 0 else found
        }
    }

    var selectedIndex by remember(initialIdx) { mutableStateOf(initialIdx) }
    var selectedGenre by remember(initialIdx, initial) {
        mutableStateOf(initialIdx?.let { defaultGenreFor(it, initial?.genre) })
    }

    fun selectCatalog(index: Int) {
        selectedIndex = index
        selectedGenre = defaultGenreFor(index, null)
    }

    val selected = selectedIndex?.let { catalogs.getOrNull(it) }
    val types = remember(catalogs) { catalogs.map { it.catalog.type }.distinct() }
    val genreExtra = selected?.catalog?.extras?.firstOrNull { it.name == "genre" }
    val genres = remember(genreExtra) {
        genreExtra?.options?.filter { it.isNotEmpty() }?.distinct().orEmpty()
    }
    val hasGenres = genres.isNotEmpty()
    val addonCount = remember(catalogs) { catalogs.map { it.addon.id }.distinct().size }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.textTertiary.copy(alpha = 0.5f)),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = "Browse catalogues", style = AppText.headline)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Choose an addon catalogue to browse. Search filters are separate.",
                style = AppText.caption,
            )
            Spacer(modifier = Modifier.height(18.dp))

            if (selected == null) {
                Text(
                    text = "No browseable addon catalogues are available.",
                    style = AppText.body,
                )
            } else {
                DiscoverDropdown(
                    label = "Type",
                    value = stremioTypeLabel(selected.catalog.type),
                    options = types.map { it to stremioTypeLabel(it) },
                    onSelect = { chosenType ->
                        val idx = catalogs.indexOfFirst { it.catalog.type == chosenType }
                        if (idx >= 0) selectCatalog(idx)
                    },
                    testTag = "stremio_discover_type",
                )
                Spacer(modifier = Modifier.height(12.dp))

                val matchingCatalogs = catalogs.withIndex()
                    .filter { it.value.catalog.type == selected.catalog.type }
                    .map { it.index to "${it.value.addon.name} · ${it.value.catalog.name}" }
                DiscoverDropdown(
                    label = "Catalogue",
                    helper = "${catalogs.size} catalogues from $addonCount addon${if (addonCount == 1) "" else "s"}",
                    value = "${selected.addon.name} · ${selected.catalog.name}",
                    options = matchingCatalogs,
                    onSelect = { idx -> selectCatalog(idx) },
                    testTag = "stremio_discover_catalogue",
                )
                Spacer(modifier = Modifier.height(12.dp))

                val genreOptions = buildList {
                    if (genreExtra?.isRequired != true || !hasGenres) {
                        add("" to "All genres")
                    }
                    if (hasGenres) {
                        for (g in genres) add(g to g)
                    }
                }
                DiscoverDropdown(
                    label = "Genre",
                    value = selectedGenre ?: "All genres",
                    options = genreOptions,
                    enabled = hasGenres,
                    onSelect = { g -> selectedGenre = g.ifEmpty { null } },
                    testTag = "stremio_discover_genre",
                )
                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        onResult(
                            StremioDiscoverSheetResult(
                                selection = StremioDiscoverSelection(
                                    addon = selected.addon,
                                    catalog = selected.catalog,
                                    genre = selectedGenre,
                                ),
                                searchFilters = false,
                            ),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("stremio_discover_browse_button"),
                ) {
                    Text(
                        text = "Browse",
                        style = AppText.body.copy(fontWeight = FontWeight.Bold, color = Color.White),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                onClick = {
                    onResult(StremioDiscoverSheetResult(selection = null, searchFilters = true))
                },
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .testTag("stremio_discover_search_filters_button"),
            ) {
                Text("Search result filters")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> DiscoverDropdown(
    label: String,
    value: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    testTag: String,
    helper: String? = null,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        ExposedDropdownMenuBox(
            expanded = expanded && enabled,
            onExpandedChange = { if (enabled) expanded = !expanded },
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = {},
                readOnly = true,
                enabled = enabled,
                singleLine = true,
                label = {
                    Text(
                        text = label,
                        style = AppText.caption.copy(
                            color = if (enabled) AppColors.accent else AppColors.textTertiary,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.07.sp,
                        ),
                    )
                },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled)
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = AppColors.surface2,
                    unfocusedContainerColor = if (enabled) AppColors.surface2 else AppColors.surface2.copy(alpha = 0.45f),
                    disabledContainerColor = AppColors.surface2.copy(alpha = 0.45f),
                    focusedBorderColor = AppColors.accent.copy(alpha = 0.5f),
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor()
                    .testTag(testTag),
            )
            ExposedDropdownMenu(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false },
                modifier = Modifier.background(AppColors.surface2),
            ) {
                for ((key, optionLabel) in options) {
                    val isCurrent = optionLabel == value
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = optionLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = AppText.body.copy(
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) AppColors.accent else AppColors.textPrimary,
                                ),
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(key)
                        },
                    )
                }
            }
        }
        if (helper != null) {
            Text(
                text = helper,
                style = AppText.caption.copy(color = AppColors.textTertiary),
                modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            )
        }
    }
}
