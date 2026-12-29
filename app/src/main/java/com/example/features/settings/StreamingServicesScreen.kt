/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/settings/streaming_services_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.metadata.StreamingProvidersService
import com.example.core.metadata.StreamingService
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.StreamingPrefs
import com.example.features.home.StreamingServiceCard

/**
 * Browse films and series by the service that carries them where you are
 * (Dart `streaming_services_screen.dart`).
 *
 * Logos are remote: TMDB's own `logo_path` (from `/watch/providers/movie|tv`
 * for the region) served from its image CDN at
 * `https://image.tmdb.org/t/p/original<logo_path>` — no brand artwork is
 * shipped locally, exactly like Dart. This screen browses a CATALOGUE; a
 * title opens Detail and resolves through the user's own sources.
 */
@Composable
fun StreamingServicesScreen(
    onOpen: (StreamingService) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    val regionRev by StreamingPrefs.revision.collectAsState()
    val region = remember(regionRev) { StreamingPrefs.region }
    var services by remember(region) { mutableStateOf<List<StreamingService>?>(null) }

    LaunchedEffect(region) {
        services = null
        services = sl.getOrNull<StreamingProvidersService>()?.list(region) ?: emptyList()
    }

    val dockBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(modifier.fillMaxSize().background(AppColors.bg)) {
        FloatingGlassHeaderBar(
            title = l10n.streamingServices,
            showBack = true,
            onBack = onBack,
        )
        val loaded = services
        when {
            loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AppColors.accent)
            }
            loaded.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = l10n.streamingServicesEmpty,
                    textAlign = TextAlign.Center,
                    style = AppText.body,
                    color = AppColors.textSecondary,
                    modifier = Modifier.padding(32.dp),
                )
            }
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                // Dart: SliverGridDelegateWithMaxCrossAxisExtent(150,
                // childAspectRatio 128/92, main 14, cross 12), padding 16.
                val cols = maxOf(2, ((maxWidth.value - 32f) / 150f).toInt().coerceAtLeast(1))
                val cellW = (maxWidth - 32.dp - 12.dp * (cols - 1)) / cols
                val cardH = cellW * (92f / 128f) - 22.dp
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 0.dp,
                        bottom = dockBottom + 110.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = l10n.streamingServicesMetadataNote,
                            style = AppText.caption,
                            color = AppColors.textTertiary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                        )
                    }
                    gridItems(loaded, key = { "service-${it.id}" }) { service ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            StreamingServiceCard(
                                service = service,
                                width = cellW,
                                height = cardH,
                                onTap = { onOpen(service) },
                            )
                            Spacer(Modifier.height(6.dp))
                            // Named here but not in the Home rail: this is the
                            // whole regional list, most of it unrecognisable
                            // from the mark alone.
                            Text(
                                text = service.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                style = AppText.caption,
                                color = AppColors.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}
