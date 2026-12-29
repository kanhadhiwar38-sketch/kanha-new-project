/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/detail_tabs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.locale.appStrings
import com.example.core.metadata.EnrichmentSeasonEntry
import com.example.core.metadata.TitleBadges
import com.example.core.metadata.formatRuntime
import com.example.core.models.CastMember
import com.example.core.models.MediaDetail
import com.example.core.models.MediaRelation
import com.example.core.models.PersonSource
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.ui.SizedCachedImage
import java.util.Locale

/**
 * Overview tab as LazyColumn items: meta row, credits, synopsis, genres,
 * cast/creators, seasons, relations, details card, tags.
 * Genre/tag taps (metadata-catalogue browse) and person-page taps are not
 * wired — those destinations are not ported; chips render as information.
 */
internal fun LazyListScope.detailOverviewSection(
    detail: MediaDetail,
    synopsis: String,
    cast: List<CastMember>,
    relations: List<MediaRelation>,
    seasons: List<EnrichmentSeasonEntry>,
    badges: TitleBadges?,
    extrasSettled: Boolean,
    isReading: Boolean,
    sourceName: String,
    descExpanded: Boolean,
    onToggleDesc: () -> Unit,
    onOpenRelation: (MediaRelation) -> Unit,
) {
    // Sections that land during the first enrichment cycle fade in
    // (Dart `_Reveal(animate: loading)`); once settled they are simply
    // there. The one quiet extras retry is driven from the page body,
    // not from an invisible LazyColumn item — that item inserted/removed
    // itself on every loading toggle and re-armed on scroll, which read
    // as the whole page refreshing.
    val reveal = !extrasSettled
    item(key = "ov_meta") {
        OverviewMeta(
            year = detail.year,
            runtime = formatRuntime(detail.durationMins),
            badges = badges,
            score = detail.score,
        )
        OverviewCredits(badges)
    }
    if (synopsis.isNotEmpty()) {
        item(key = "ov_synopsis") {
            OverviewSynopsis(
                text = synopsis,
                expanded = descExpanded,
                onToggle = onToggleDesc,
            )
        }
    }
    if (detail.genres.isNotEmpty()) {
        item(key = "ov_genres") {
            GenreChipsRow(detail.genres)
        }
    }

    // On a manga the cast holds characters AND the people who made it; keep
    // them as two labelled rows (Dart `_OverviewTab`).
    val staff = cast.filter { it.person?.source == PersonSource.ANILIST_STAFF }
    val people = if (staff.isEmpty() || staff.size == cast.size) {
        cast
    } else {
        cast.filter { it !in staff }
    }
    val crew = if (staff.isEmpty() || staff.size == cast.size) emptyList() else staff

    if (people.isNotEmpty()) {
        item(key = "ov_cast") {
            Reveal(animate = reveal) {
                val l10n = appStrings()
                SectionHeader(if (isReading) l10n.characters else l10n.cast)
                CastRow(people)
            }
        }
    }
    if (crew.isNotEmpty()) {
        item(key = "ov_crew") {
            Reveal(animate = reveal) {
                val l10n = appStrings()
                SectionHeader(l10n.creators)
                CastRow(crew)
            }
        }
    }
    if (seasons.isNotEmpty()) {
        item(key = "ov_seasons") {
            Reveal(animate = reveal) {
            val l10n = appStrings()
            SectionHeader(l10n.seasons)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(seasons, key = { i, s -> "season_${s.malId}_$i" }) { _, s ->
                    // Dart `_asRelation`: "Season N", current season gets
                    // "Season N · Watching"; tap opens that season's own
                    // detail page (malId + anilistId both travel).
                    val asRelation = MediaRelation(
                        title = s.title,
                        cover = s.cover,
                        relation = if (s.isCurrent) {
                            "${l10n.seasonNumber(s.number)} · ${l10n.statusWatching}"
                        } else {
                            l10n.seasonNumber(s.number)
                        },
                        malId = s.malId,
                        anilistId = s.anilistId,
                    )
                    RelationCard(
                        relation = asRelation,
                        onTap = { onOpenRelation(asRelation) },
                    )
                }
            }
            }
        }
    }
    // Relations left once seasons are lifted out: a prequel is also a
    // season, and showing it twice is the same title twice on one screen.
    val seasonMalIds = seasons.mapNotNull { it.malId }.toSet()
    val seasonAnilistIds = seasons.mapNotNull { it.anilistId }.toSet()
    val rest = if (seasons.isEmpty()) {
        relations
    } else {
        relations.filter {
            (it.malId == null || it.malId !in seasonMalIds) &&
                (it.anilistId == null || it.anilistId !in seasonAnilistIds)
        }
    }
    if (rest.isNotEmpty()) {
        item(key = "ov_relations") {
            Reveal(animate = reveal) {
                val l10n = appStrings()
                SectionHeader(l10n.relations)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(rest, key = { i, r -> "rel_${r.malId}_${r.anilistId}_$i" }) { _, r ->
                        RelationCard(relation = r, onTap = { onOpenRelation(r) })
                    }
                }
            }
        }
    }

    item(key = "ov_details") {
        val l10n = appStrings()
        SectionHeader(l10n.details)
        DetailsCard(detail = detail, sourceName = sourceName, isReading = isReading)
        Spacer(Modifier.height(40.dp))
    }
}

/**
 * Dart `_Reveal`: a section that lands while the page is still loading
 * fades in over 350ms instead of popping; [animate] false (page already
 * settled) renders it plainly, so returning to the tab never re-fades.
 */
@Composable
private fun Reveal(animate: Boolean, content: @Composable () -> Unit) {
    val alpha = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animate) {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 350,
                    easing = CubicBezierEasing(0.5f, 0f, 0.14f, 1f),
                ),
            )
        }
    }
    Column(Modifier.alpha(alpha.value)) { content() }
}

@Composable
private fun SectionHeader(text: String) {
    // Dart `_OverviewTab._header`: headline 20/700, normal case, 16/24/16/12.
    Text(
        text,
        style = AppText.headline.copy(
            color = AppColors.textPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        ),
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 12.dp),
    )
}

@Composable
private fun OverviewMeta(
    year: String?,
    runtime: String?,
    badges: TitleBadges?,
    score: Int?,
) {
    val strong = AppText.headline.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold)
    val imdb = Color(0xFFF5C518)
    Row(
        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!year.isNullOrEmpty()) Text(year, style = strong)
        if (runtime != null) Text(runtime, style = strong)
        badges?.ageRating?.let { MetaBadge(it) }
        val imdbRating = badges?.imdbRating
        if (imdbRating != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "IMDb",
                    style = AppText.caption.copy(
                        color = imdb,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                )
                Spacer(Modifier.width(5.dp))
                Text(imdbRating, style = strong.copy(color = imdb))
            }
        } else if (score != null && score > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Star,
                    contentDescription = null,
                    tint = AppColors.accent,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    String.format(Locale.US, "%.1f", score / 10.0),
                    style = strong,
                )
            }
        }
    }
}

@Composable
private fun MetaBadge(text: String) {
    // Dart `_MetaBadge`: outlined chip, radius 4, pad 6x2, caption 11/700.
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

@Composable
private fun OverviewCredits(badges: TitleBadges?) {
    if (badges == null) return
    val lines = buildList {
        if (badges.directors.isNotEmpty()) {
            add("Director" to badges.directors.joinToString(", "))
        }
        if (badges.writers.isNotEmpty()) {
            add("Writer" to badges.writers.joinToString(", "))
        }
        if (badges.creators.isNotEmpty()) {
            add("Creator" to badges.creators.joinToString(", "))
        }
    }
    if (lines.isEmpty()) return
    Column(Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp)) {
        lines.forEach { (label, value) ->
            Row {
                Text(
                    label,
                    style = AppText.caption.copy(color = AppColors.textTertiary),
                    modifier = Modifier.width(72.dp),
                )
                Text(
                    value,
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun OverviewSynopsis(text: String, expanded: Boolean, onToggle: () -> Unit) {
    val l10n = appStrings()
    Column(
        Modifier
            .padding(start = 16.dp, top = 4.dp, end = 16.dp)
            .clickable { onToggle() },
    ) {
        Text(
            text,
            style = AppText.body,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (expanded) l10n.watchSeeLess else l10n.readMore,
            style = AppText.caption.copy(
                color = AppColors.accent,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenreChipsRow(genres: List<String>) {
    // Dart `_GenreChip`: accentSoft fill, radius 16, pad 13x7, caption 13/600 accent.
    FlowRow(
        modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        genres.forEach { genre ->
            Box(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppColors.accentSoft)
                    .padding(horizontal = 13.dp, vertical = 7.dp),
            ) {
                Text(
                    genre,
                    style = AppText.caption.copy(
                        color = AppColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CastRow(members: List<CastMember>) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(members, key = { i, m -> "${m.name}_$i" }) { _, member ->
            CastCard(member)
        }
    }
}

@Composable
private fun CastCard(member: CastMember) {
    // Dart `_avatarFor`: 80dp phone, 88dp at 420+, 100dp at 600+.
    val widthDp = LocalConfiguration.current.screenWidthDp
    val avatar = when {
        widthDp >= 600 -> 100.dp
        widthDp >= 420 -> 88.dp
        else -> 80.dp
    }
    Column(
        modifier = Modifier.width(avatar + 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(avatar)
                .clip(CircleShape)
                .background(AppColors.surface2)
                .border(1.dp, AppColors.hairline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (!member.photo.isNullOrEmpty()) {
                SizedCachedImage(
                    imageUrl = member.photo,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            } else {
                Text(
                    initialsOf(member.name),
                    style = AppText.headline.copy(
                        color = AppColors.textSecondary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            member.name,
            style = AppText.caption.copy(
                color = AppColors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (!member.role.isNullOrEmpty()) {
            Text(
                member.role,
                style = AppText.caption.copy(
                    color = AppColors.textSecondary,
                    fontSize = 11.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (parts.isEmpty()) return ""
    if (parts.size == 1) {
        val w = parts.first()
        return if (w.length <= 2) w.uppercase(Locale.ROOT) else w.substring(0, 2)
    }
    return "${parts.first()[0]}${parts.last()[0]}".uppercase(Locale.ROOT)
}

@Composable
private fun RelationCard(relation: MediaRelation, onTap: () -> Unit) {
    Column(
        Modifier
            .width(112.dp)
            .clickable { onTap() },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(AppColors.surface2),
        ) {
            if (!relation.cover.isNullOrEmpty()) {
                SizedCachedImage(
                    imageUrl = relation.cover,
                    contentDescription = relation.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (!relation.relation.isNullOrEmpty()) {
            Text(
                relation.relation.uppercase(Locale.ROOT),
                style = AppText.caption.copy(
                    color = AppColors.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            relation.title,
            style = AppText.caption.copy(color = AppColors.textPrimary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Details card embedded in Overview (Dart `_DetailsTab` embedded mode). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailsCard(detail: MediaDetail, sourceName: String, isReading: Boolean) {
    val l10n = appStrings()
    var showSpoilers by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(AppColors.surface)
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 6.dp),
        ) {
            if (sourceName.isNotEmpty()) {
                DetailRow(l10n.playerInfoSource, sourceName)
            }
            val status = statusLabel(detail.status)
            if (status.isNotEmpty()) DetailRow(l10n.status, status)
            if (!detail.year.isNullOrEmpty()) DetailRow(l10n.year, detail.year)
            DetailRow(
                if (isReading) l10n.chapters else l10n.episodes,
                detail.episodes.size.toString(),
            )
            if (detail.studios.isNotEmpty()) {
                DetailRow(l10n.studio, detail.studios.joinToString(", "))
            }
            detail.format?.let { DetailRow(l10n.format, it) }
            detail.durationMins?.let { DetailRow(l10n.duration, "$it min") }
            detail.score?.let {
                DetailRow(l10n.score, "${String.format(Locale.US, "%.1f", it / 10.0)} / 10")
            }
            detail.popularity?.let { DetailRow(l10n.popularity, thousands(it)) }
            detail.favourites?.let { DetailRow(l10n.favourites, thousands(it)) }
            detail.sourceMaterial?.let { DetailRow(l10n.sourceMaterial, it) }
            detail.country?.let { DetailRow(l10n.country, countryName(it)) }
            airedRange(detail)?.let { DetailRow(l10n.aired, it) }
            if (!detail.nativeTitle.isNullOrEmpty()) {
                DetailRow(l10n.nativeTitle, detail.nativeTitle)
            }
            if (detail.synonyms.isNotEmpty()) {
                DetailRow(l10n.alsoKnownAs, detail.synonyms.take(5).joinToString(" · "))
            }
            if (detail.cast.isNotEmpty()) {
                DetailRow(l10n.cast, detail.cast.joinToString(", "))
            }
        }
        if (detail.tags.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                l10n.tags,
                style = AppText.caption.copy(color = AppColors.textTertiary),
            )
            Spacer(Modifier.height(10.dp))
            val spoilers = detail.tags.filter { it.isSpoiler }
            val shown = if (showSpoilers) detail.tags else detail.tags.filter { !it.isSpoiler }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                shown.forEach { tag ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (tag.isSpoiler) AppColors.accentSoft else AppColors.surface2,
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            if (tag.rank == null) tag.name else "${tag.name}  ${tag.rank}%",
                            style = AppText.caption.copy(
                                color = if (tag.isSpoiler) {
                                    AppColors.accent
                                } else {
                                    AppColors.textPrimary
                                },
                            ),
                        )
                    }
                }
            }
            if (spoilers.isNotEmpty() && !showSpoilers) {
                Text(
                    l10n.showSpoilerTags(spoilers.size),
                    style = AppText.caption.copy(color = AppColors.accent),
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .clickable { showSpoilers = true },
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
    ) {
        Text(
            label,
            style = AppText.caption.copy(color = AppColors.textTertiary),
            modifier = Modifier.width(110.dp),
        )
        Text(
            value,
            style = AppText.caption.copy(color = AppColors.textPrimary),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun airedRange(detail: MediaDetail): String? {
    val from = detail.startDate ?: return null
    val start = ymd(from) ?: from.take(10)
    val to = detail.endDate
    if (to == null) {
        return if (detail.status == com.example.core.models.MediaStatus.ONGOING) "$start  —" else start
    }
    return "$start  —  ${ymd(to) ?: to.take(10)}"
}

private fun ymd(iso: String): String? {
    val parts = iso.take(10).split("-")
    if (parts.size != 3) return null
    return "${parts[2]}/${parts[1]}/${parts[0]}"
}

private fun thousands(n: Int): String =
    String.format(Locale.US, "%,d", n)

private fun countryName(code: String): String = when (code.uppercase(Locale.ROOT)) {
    "JP" -> "Japan"
    "KR" -> "South Korea"
    "CN" -> "China"
    "TW" -> "Taiwan"
    "US" -> "United States"
    else -> code.uppercase(Locale.ROOT)
}
