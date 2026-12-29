/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/metadata_switch_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.TrackerHub
import com.example.core.zmode.AnimeProvider
import com.example.core.zmode.MetadataProviderPrefs
import com.example.core.zmode.StreamKind
import com.example.core.zmode.VideoProvider
import com.example.core.zmode.ZModePrefs

enum class MetadataAxis { ANIME, VIDEO }

fun metadataAxisFor(mode: ContentMode, kind: StreamKind): MetadataAxis =
    if (mode == ContentMode.ANIME && kind == StreamKind.MOVIE) MetadataAxis.VIDEO else MetadataAxis.ANIME

fun malListNeedsLogin(): Boolean =
    sl.isRegistered<TrackerHub>() &&
        sl.get<TrackerHub>().connected.none {
            it.displayName.lowercase().contains("myanimelist")
        }

private data class ProviderBrand(
    val mark: String,
    val colour: Color,
    val name: String,
    val blurb: String,
)

private fun animeBrand(p: AnimeProvider): ProviderBrand = when (p) {
    AnimeProvider.MAL -> ProviderBrand("MAL", Color(0xFF2E51A2), "MyAnimeList", "Browsing works signed out")
    AnimeProvider.ANILIST -> ProviderBrand("AL", Color(0xFF02A9FF), "AniList", "Browse and your list, signed out or in")
}

private fun videoBrand(p: VideoProvider): ProviderBrand = when (p) {
    VideoProvider.SIMKL -> ProviderBrand("SK", Color(0xFF19212B), "Simkl", "Public catalogue, no sign-in needed")
    VideoProvider.TMDB -> ProviderBrand("TM", Color(0xFF01B4E4), "TMDB", "Full artwork, genres and filters")
}

private val stremioBrand = ProviderBrand("ST", Color(0xFF7B5BF5), "Stremio", "Browse with your installed addons")

/**
 * Sheet behind the Home wordmark: swap metadata provider, Source Catalogue,
 * or Stremio without leaving Home.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataSwitchSheet(
    onPicked: (HomeCatalogueKind) -> Unit,
    onDismiss: () -> Unit,
    sourceCatalogueSelected: Boolean? = null,
    stremioCatalogueSelected: Boolean? = null,
) {
    val prefs = sl.getOrNull<MetadataProviderPrefs>()
    if (prefs == null) {
        onDismiss()
        return
    }
    val l10n = appStrings()
    val stremioSelected = stremioCatalogueSelected ?: HomeCataloguePrefs.stremioSelected
    val sourceSelected = sourceCatalogueSelected ?: HomeCataloguePrefs.sourceSelected
    val sourceCatalogueActive = sourceSelected && !stremioSelected
    val modeCubit = sl.getOrNull<ContentModeCubit>()
    val mode = modeCubit?.state ?: ContentMode.ANIME
    val animeFirst = metadataAxisFor(mode, ZModePrefs.streamKind) == MetadataAxis.ANIME
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.textTertiary.copy(alpha = 0.5f)),
            )

            @Composable
            fun animeSection() {
                SheetSectionLabel(title = l10n.animeMetadata, blurb = l10n.animeMetadataSubtitle)
                for (p in AnimeProvider.entries) {
                    ProviderRow(
                        brand = animeBrand(p),
                        selected = !sourceSelected && !stremioSelected && prefs.anime == p,
                        warning = if (p == AnimeProvider.MAL && malListNeedsLogin()) l10n.malLoginForLists else null,
                        onTap = {
                            prefs.setAnime(p)
                            onPicked(HomeCatalogueKind.METADATA)
                        },
                    )
                }
            }

            @Composable
            fun videoSection() {
                SheetSectionLabel(title = l10n.videoMetadata, blurb = l10n.videoMetadataSubtitle)
                for (p in VideoProvider.entries) {
                    ProviderRow(
                        brand = videoBrand(p),
                        selected = !sourceSelected && !stremioSelected && prefs.video == p,
                        onTap = {
                            prefs.setVideo(p)
                            onPicked(HomeCatalogueKind.METADATA)
                        },
                    )
                }
            }

            if (animeFirst) {
                animeSection()
                Spacer(modifier = Modifier.height(6.dp))
                videoSection()
            } else {
                videoSection()
                Spacer(modifier = Modifier.height(6.dp))
                animeSection()
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = AppColors.hairline,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable {
                        onPicked(
                            if (sourceCatalogueActive) HomeCatalogueKind.METADATA else HomeCatalogueKind.SOURCE,
                        )
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .testTag("metadata_switch_source_catalogue"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AppColors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Extension,
                        contentDescription = null,
                        tint = AppColors.accent,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Source Catalogue",
                        style = AppText.body.copy(fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary),
                    )
                    Text(
                        text = "Show installed source lists in Home",
                        style = AppText.caption.copy(color = AppColors.textTertiary),
                    )
                }
                Switch(
                    checked = sourceCatalogueActive,
                    onCheckedChange = { selected ->
                        onPicked(if (selected) HomeCatalogueKind.SOURCE else HomeCatalogueKind.METADATA)
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = AppColors.accent),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable {
                        if (!stremioSelected) modeCubit?.setMode(ContentMode.ANIME)
                        onPicked(
                            if (stremioSelected) HomeCatalogueKind.METADATA else HomeCatalogueKind.STREMIO,
                        )
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .testTag("metadata_switch_stremio"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InitialsMark(brand = stremioBrand, size = 40.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Stremio",
                        style = AppText.body.copy(fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary),
                    )
                    Text(
                        text = if (stremioSelected) {
                            "Showing installed addon catalogues"
                        } else {
                            "Browse with your installed addons"
                        },
                        style = AppText.caption.copy(color = AppColors.textTertiary),
                    )
                }
                Switch(
                    checked = stremioSelected,
                    onCheckedChange = { selected ->
                        if (selected) modeCubit?.setMode(ContentMode.ANIME)
                        onPicked(if (selected) HomeCatalogueKind.STREMIO else HomeCatalogueKind.METADATA)
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = AppColors.accent),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SheetSectionLabel(title: String, blurb: String) {
    Column(modifier = Modifier.padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 8.dp)) {
        Text(text = title, style = AppText.headline)
        Spacer(modifier = Modifier.height(1.dp))
        Text(text = blurb, style = AppText.caption.copy(color = AppColors.textTertiary))
    }
}

@Composable
private fun ProviderRow(
    brand: ProviderBrand,
    selected: Boolean,
    onTap: () -> Unit,
    warning: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .background(if (selected) AppColors.accentSoft else Color.Transparent)
            .clickable(onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("metadata_provider_${brand.mark.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InitialsMark(brand = brand, size = 34.dp)
        Spacer(modifier = Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = brand.name,
                style = AppText.body.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) AppColors.accent else AppColors.textPrimary,
                ),
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = warning ?: brand.blurb,
                style = AppText.caption.copy(
                    color = if (warning != null) Color(0xFFE6B450) else AppColors.textTertiary,
                ),
            )
        }
        if (selected) {
            Spacer(modifier = Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = AppColors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun InitialsMark(
    brand: ProviderBrand,
    size: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(9.dp))
            .background(brand.colour),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = brand.mark,
            style = AppText.caption.copy(
                color = Color.White,
                fontSize = if (brand.mark.length > 2) 10.sp else 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.2).sp,
            ),
        )
    }
}
