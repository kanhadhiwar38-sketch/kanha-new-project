/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/detail_hero.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.FloatingGlassCircleButton
import com.example.core.ui.SizedCachedImage
import com.example.core.ui.homeHeroArt

/** First candidate that is neither null nor blank (Dart `?.trim().isNotEmpty`). */
internal fun firstNonBlank(vararg candidates: String?): String? =
    candidates.firstOrNull { !it.isNullOrBlank() }

/** Hero artwork plus the headers that belong to the chosen URL's source. */
internal data class HeroArt(
    val url: String?,
    val headers: Map<String, String>?,
)

/**
 * The one hero-art chain, shared by the opening preview, the loaded body
 * and the failure banner so the picture never swaps between them
 * (Dart `_DetailOpeningPreview` + the phone body in `detail_screen.dart`):
 *
 * backdrop = (anime ? TMDB backdrop : null) ?? detail.banner ?? item.banner
 *            ?? item.landscapePoster, blank strings skipped at every step;
 * poster   = detail.cover ?? item.cover;
 * art      = homeHeroArt(poster, backdrop) — plain wide backdrop first
 *            (TMDB upgraded to `original`), poster only with no backdrop.
 *
 * Headers travel with the URL they were issued for: a backdrop (AniList /
 * TMDB / catalogue landscape) carries none in the models, so it is fetched
 * headerless; the poster fallback uses the cover headers of whichever side
 * supplied the cover. Sending the cover's source headers (e.g. a
 * Cloudflare `Referer`/`Cookie`) to a TMDB/AniList backdrop — or the
 * detail's headers with the item's cover — is how the hero came up blank
 * or with another title's art.
 */
internal fun heroArtFor(
    item: MediaItem,
    detail: MediaDetail? = null,
    tmdbBackdrop: String? = null,
): HeroArt {
    val backdrop = firstNonBlank(
        if ((detail?.type ?: item.type) == ProviderType.ANIME) tmdbBackdrop else null,
        detail?.banner,
        item.banner,
        item.landscapePoster,
    )
    val detailCover = detail?.cover?.takeIf { it.isNotBlank() }
    val poster = detailCover ?: item.cover?.takeIf { it.isNotBlank() }
    val posterHeaders = if (detailCover != null) {
        detail?.coverHeaders
    } else {
        item.coverHeaders
    }
    val url = homeHeroArt(poster, backdrop)?.takeIf { it.isNotBlank() }
    return HeroArt(
        url = url,
        headers = if (backdrop != null) null else posterHeaders,
    )
}

/**
 * Hero header: backdrop art and the action buttons.
 *
 * The autoplaying muted trailer backdrop (`_HeroTrailer` /
 * `_NativeHeroTrailer`, detail_native_trailer.dart) is NOT ported: it needs
 * the native trailer player + YouTube stream extraction, which are not wired
 * in this build. The static cover backdrop — Dart's placeholder/fallback
 * layer under the trailer — is what renders, exactly as Dart does when no
 * trailer id resolves. No fake player is substituted.
 */
@Composable
internal fun DetailHero(
    coverUrl: String?,
    coverHeaders: Map<String, String>?,
    title: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        if (coverUrl.isNullOrEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(AppColors.surface2),
            )
        } else {
            SizedCachedImage(
                imageUrl = coverUrl,
                contentDescription = title,
                headers = coverHeaders,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Dart `_HeroFade`: eight soft steps from clear to the page colour,
        // fully solid before the very bottom so no edge of the picture can
        // show through, plus a black top shade behind the status bar.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to AppColors.bg.copy(alpha = 0.0f),
                        0.14f to AppColors.bg.copy(alpha = 0.04f),
                        0.30f to AppColors.bg.copy(alpha = 0.14f),
                        0.46f to AppColors.bg.copy(alpha = 0.34f),
                        0.62f to AppColors.bg.copy(alpha = 0.62f),
                        0.78f to AppColors.bg.copy(alpha = 0.86f),
                        0.90f to AppColors.bg,
                        1.0f to AppColors.bg,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.6f),
                        0.3f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        // Two solid rows of page colour at (and just past) the bottom edge,
        // so a half-covered pixel row can never peek through as a line.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 2.dp)
                .fillMaxWidth()
                .height(4.dp)
                .background(AppColors.bg),
        )
    }
}

/**
 * Back control shared by the opening preview and the loaded hero.
 * Dart: 44dp floating-glass circle, `arrow_back_ios_new` 20dp, sitting
 * 14dp from the start edge inside a 62dp leading slot under the status bar.
 */
@Composable
internal fun DetailBackButton(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val l10n = appStrings()
    Box(
        modifier = modifier
            .statusBarsPadding()
            .padding(start = 14.dp)
            .size(width = 62.dp, height = 56.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        FloatingGlassCircleButton(
            icon = Icons.Rounded.ArrowBackIosNew,
            contentDescription = l10n.back,
            onClick = onBack,
            iconColor = Color.White,
            iconSize = 20.dp,
            size = 44.dp,
        )
    }
}

/**
 * Full-width WHITE Play button (black label) — Netflix-style, pill ends on
 * phone. [loading] keeps the normal look while episodes are still arriving:
 * dimming would say "there is nothing to play", which isn't known yet.
 */
@Composable
internal fun DetailPlayButton(
    label: String,
    onPressed: (() -> Unit)?,
    icon: ImageVector = Icons.Rounded.PlayArrow,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val enabled = onPressed != null
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .alpha(if (enabled || loading) 1f else 0.4f)
            .clip(RoundedCornerShape(26.dp))
            .background(Color.White)
            .semantics { role = Role.Button; contentDescription = label }
            .clickable(enabled = enabled) { onPressed?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Color.Black, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = AppText.button.copy(color = Color.Black))
        }
    }
}

/**
 * Gray Download circle (surface2, 52dp) beside Play on phone. The label is
 * the tooltip / screen-reader name ("Download S1:E1" etc.).
 */
@Composable
internal fun DetailDownloadButton(
    label: String,
    onPressed: (() -> Unit)?,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(52.dp)
            .alpha(if (onPressed != null || loading) 1f else 0.4f)
            .clip(CircleShape)
            .background(AppColors.surface2)
            .semantics { role = Role.Button; contentDescription = label }
            .clickable(enabled = onPressed != null) { onPressed?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.FileDownload,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Small outlined chip beside the hero title — "4K", "HD", "18+" (Dart `_MetaBadge`). */
@Composable
internal fun DetailMetaBadge(text: String) {
    Box(
        Modifier
            .border(1.dp, AppColors.textSecondary, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text,
            style = AppText.caption.copy(
                color = AppColors.textPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}
