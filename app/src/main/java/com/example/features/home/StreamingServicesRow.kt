/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/streaming_services_row.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.metadata.StreamingProvidersService
import com.example.core.metadata.StreamingService
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.ui.RowSkeleton
import com.example.core.ui.StreamingPrefs

private const val MAX_RAIL_SERVICES = 12

/**
 * Horizontal rail of regional TMDB streaming services for Home and Search.
 */
@Composable
fun StreamingServicesRow(
    onOpen: (StreamingService) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
    homeStyle: Boolean = false,
    firstAutofocus: Boolean = false,
) {
    val l10n = appStrings()
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    val home = isTv && homeStyle
    val regionRev by StreamingPrefs.revision.collectAsState()
    val region = remember(regionRev) { StreamingPrefs.region }

    var loaded by remember(region) { mutableStateOf<List<StreamingService>?>(null) }

    LaunchedEffect(region) {
        loaded = null
        val svc = sl.getOrNull<StreamingProvidersService>()
        loaded = svc?.list(region) ?: emptyList()
    }

    val tileW = when {
        home -> 108.dp
        isTv -> 168.dp
        else -> 128.dp
    }
    val tileH = when {
        home -> 60.dp
        isTv -> 92.dp
        else -> 70.dp
    }

    val all = loaded
    if (all == null) {
        RowSkeleton(itemWidth = tileW, itemHeight = tileH, modifier = modifier)
        return
    }
    if (all.isEmpty()) return

    val services = remember(all) { all.take(MAX_RAIL_SERVICES) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (home) 12.dp else if (isTv) 48.dp else 16.dp,
                    top = if (home) 18.dp else 26.dp,
                    end = if (isTv) 48.dp else 16.dp,
                    bottom = if (home) 10.dp else 14.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = l10n.streamingServices,
                maxLines = if (home && !isTv) 1 else Int.MAX_VALUE,
                overflow = if (home && !isTv) TextOverflow.Ellipsis else TextOverflow.Clip,
                style = when {
                    home && !isTv -> AppText.homeShelfTitle
                    home -> AppText.headline.copy(
                        color = Color.White.copy(alpha = 0.86f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    isTv -> AppText.headline.copy(
                        color = AppColors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                    )
                    else -> AppText.headline
                },
                modifier = Modifier.weight(1f),
            )
            if (!isTv) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onSeeAll)
                        .padding(start = 8.dp)
                        .testTag("streaming_services_see_all"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = l10n.seeAll,
                        style = AppText.caption.copy(color = AppColors.accent),
                    )
                }
            }
        }

        LazyRow(
            contentPadding = if (home) {
                PaddingValues(start = 4.dp, end = 40.dp)
            } else {
                PaddingValues(horizontal = if (isTv) 48.dp else 16.dp)
            },
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isTv) tileH + 26.dp else tileH),
        ) {
            items(
                count = services.size + if (isTv) 1 else 0,
                key = { i -> if (i < services.size) "svc_${services[i].id}" else "svc_see_all" },
            ) { i ->
                Box(contentAlignment = Alignment.TopCenter) {
                    if (isTv && i == services.size) {
                        SeeAllServiceCard(
                            width = tileW,
                            height = tileH,
                            onTap = onSeeAll,
                        )
                    } else {
                        val svc = services[i]
                        StreamingServiceCard(
                            service = svc,
                            width = tileW,
                            height = tileH,
                            autofocus = firstAutofocus && i == 0,
                            onTap = { onOpen(svc) },
                        )
                    }
                }
            }
        }

        if (isTv) {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SeeAllServiceCard(
    width: Dp,
    height: Dp,
    onTap: () -> Unit,
) {
    val l10n = appStrings()
    val shape = RoundedCornerShape(18.dp)
    TvFocusable(
        onTap = onTap,
        variant = TvFocusVariant.FLOAT,
        scale = 1.06f,
        borderRadius = 18.dp,
        semanticLabel = l10n.seeAll,
        modifier = Modifier.testTag("tv_service_rail_see_all"),
    ) { focused ->
        Column(
            modifier = Modifier
                .size(width = width, height = height)
                .clip(shape)
                .background(AppColors.surface2, shape)
                .then(
                    if (focused) Modifier.border(2.dp, AppColors.accent, shape) else Modifier,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.GridView,
                contentDescription = l10n.seeAll,
                tint = if (focused) AppColors.accent else AppColors.textSecondary,
                modifier = Modifier.size(26.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = l10n.seeAll,
                style = AppText.caption.copy(
                    color = if (focused) AppColors.accent else AppColors.textSecondary,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}
