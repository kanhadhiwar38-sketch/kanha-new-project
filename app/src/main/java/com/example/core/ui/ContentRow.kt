/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/content_row.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlin.math.min

private const val PLAIN_INITIAL_CARDS = 3

/**
 * Edge-bleed horizontal content row with optional overline, section header,
 * "See All" action, key-based placement glides, and ahead poster prefetching.
 */
@Composable
fun ContentRow(
    title: String,
    itemCount: Int,
    itemBuilder: @Composable (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    overline: String? = null,
    titleStyle: TextStyle? = null,
    itemWidth: Dp = 124.dp,
    itemWidthForIndex: ((Int) -> Dp)? = null,
    itemHeight: Dp = 210.dp,
    onSeeAll: (() -> Unit)? = null,
    itemKeys: List<String>? = null,
    prefetchUrl: ((Int) -> String?)? = null,
    prefetchHeaders: ((Int) -> Map<String, String>?)? = null,
    slideDurationMs: Int = K_SLIDE_DURATION_MS,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()

    val scrolledSideways by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 16
        }
    }

    var prevKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    val placing = remember { mutableStateMapOf<String, Offset>() }

    LaunchedEffect(itemKeys, itemWidth, itemWidthForIndex) {
        val keys = itemKeys
        if (keys == null || itemWidthForIndex != null || keys == prevKeys) {
            return@LaunchedEffect
        }
        val stepPx = with(density) { (itemWidth + 12.dp).toPx() }
        val oldIndex = HashMap<String, Int>(prevKeys.size)
        for (i in prevKeys.indices) {
            oldIndex.putIfAbsent(prevKeys[i], i)
        }
        for (i in keys.indices) {
            val from = oldIndex[keys[i]] ?: continue
            if (from != i) {
                placing[keys[i]] = Offset((from - i) * stepPx, 0f)
            }
        }
        placing.keys.retainAll(keys.toSet())
        prevKeys = keys
    }

    val prefetched = remember(itemKeys, itemCount) { HashSet<Int>() }
    val visibleMaxIndex by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        }
    }

    LaunchedEffect(visibleMaxIndex, itemCount, prefetchUrl) {
        if (prefetchUrl == null) return@LaunchedEffect
        val end = min(itemCount, visibleMaxIndex + 4)
        val widthPx = with(density) { itemWidth.roundToPx().coerceAtLeast(1) }
        for (i in (visibleMaxIndex + 1) until end) {
            if (!prefetched.add(i)) continue
            val u = prefetchUrl(i) ?: continue
            if (u.isEmpty()) continue
            val req = nativeCoverRequest(
                context = context,
                url = u,
                headers = prefetchHeaders?.invoke(i),
                crossfade = false,
            )
            val sized = ImageRequest.Builder(req).size(widthPx).build()
            context.imageLoader.enqueue(sized)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        ContentRowHeader(
            title = title,
            overline = overline,
            titleStyle = titleStyle,
            onSeeAll = onSeeAll,
        )
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(itemHeight)
                .testTag("content_row_list"),
        ) {
            items(
                count = itemCount,
                key = if (itemKeys != null) { index ->
                    val k = itemKeys.getOrNull(index)
                    if (k != null) "cell:$k" else "idx:$index"
                } else {
                    null
                },
            ) { index ->
                val itemKey = itemKeys?.getOrNull(index)
                val from = if (itemKey == null) Offset.Zero else (placing[itemKey] ?: Offset.Zero)
                val w = itemWidthForIndex?.invoke(index) ?: itemWidth
                Box(modifier = Modifier.width(w)) {
                    val slot: @Composable () -> Unit = {
                        PlacementSlide(
                            from = from,
                            durationMs = slideDurationMs,
                            onDone = {
                                if (itemKey != null) placing.remove(itemKey)
                            },
                        ) {
                            itemBuilder(index)
                        }
                    }
                    if (itemKey == null && index < PLAIN_INITIAL_CARDS) {
                        slot()
                    } else {
                        RevealItem(
                            index = index,
                            startShown = index < PLAIN_INITIAL_CARDS,
                            shouldReveal = { scrolledSideways },
                        ) {
                            slot()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContentRowHeader(
    title: String,
    overline: String?,
    titleStyle: TextStyle?,
    onSeeAll: (() -> Unit)?,
) {
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    val mobileStyle = if (isTv) null else titleStyle
    val effectiveStyle = mobileStyle ?: AppText.headline
    val strings = appStrings()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = if (onSeeAll == null) 26.dp else 12.dp,
                bottom = if (onSeeAll == null) 14.dp else 0.dp,
            ),
    ) {
        if (!overline.isNullOrEmpty()) {
            Text(text = overline, style = AppText.overline)
            Spacer(modifier = Modifier.height(2.dp))
        }
        if (onSeeAll != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = effectiveStyle,
                    maxLines = if (mobileStyle == null) Int.MAX_VALUE else 1,
                    overflow = if (mobileStyle == null) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onSeeAll,
                    colors = ButtonDefaults.textButtonColors(contentColor = AppColors.accent),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("content_row_see_all"),
                ) {
                    val labelModifier = if (mobileStyle == null) Modifier else Modifier.widthIn(max = 120.dp)
                    Text(
                        text = strings.seeAll2,
                        style = AppText.caption.copy(color = AppColors.accent),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = labelModifier,
                    )
                }
            }
        } else {
            Text(
                text = title,
                style = effectiveStyle,
                maxLines = if (mobileStyle == null) Int.MAX_VALUE else 1,
                overflow = if (mobileStyle == null) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
        }
    }
}
