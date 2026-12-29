/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/detail/detail_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.detail

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.di.sl
import com.example.core.download.ChapterDownloader
import com.example.core.download.DownloadManager
import com.example.core.locale.appStrings
import com.example.core.metadata.TitleLogoService
import com.example.core.metadata.cleanSynopsis
import com.example.core.mode.ContentMode
import com.example.core.models.Episode
import com.example.core.models.MediaDetail
import com.example.core.models.MediaItem
import com.example.core.models.MediaStatus
import com.example.core.models.MediaRelation
import com.example.core.models.ProviderType
import com.example.core.models.isFilm
import com.example.core.notify.Subscription
import com.example.core.notify.SubscriptionStore
import com.example.core.playback.MyListStore
import com.example.core.playback.ResumeStore
import com.example.core.reading.ReadStore
import com.example.core.repository.CatalogueRepository
import com.example.core.share.ShareLink
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.theme.ThemeController
import com.example.core.ui.SizedCachedImage
import com.example.core.ui.loadTmdbBanners
import com.example.core.zmode.MatchStore
import com.example.core.zmode.SourceMatcher
import com.example.core.zmode.ZCanonical
import com.example.core.zmode.ZmodeIds
import com.example.features.downloads.EpisodeDownloadSourceSheet
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Detail screen — Kotlin port of Dart `DetailScreen` (phone layout).
 *
 * Hero with centred title/logo + genres, white Play pill + download circle,
 * Z-Mode matched-source pill with "Wrong title?", My List / Notify / Share /
 * Web action row, pinned Overview / Episodes / Comments chip tabs, and the
 * episodes list (season sheet, range chips, grid, per-episode downloads).
 *
 * Deliberately NOT ported yet (documented, never faked): the player/reader
 * (episode taps go to [onPlayEpisode], which the host currently leaves as a
 * no-op), trailer hero playback, the comments feature (chip toasts
 * "coming soon"), tracker/EPUB actions, TV layout, and the in-app
 * Cloudflare WebView solve (the blocked state offers the challenge URL).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    item: MediaItem,
    onBack: () -> Unit,
    onPlayEpisode: (MediaItem, Episode) -> Unit = { _, _ -> },
    onOpenDetail: (MediaItem) -> Unit = {},
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { onBack() }

    val repo = remember { sl.getOrNull<CatalogueRepository>() }
    val cubit = remember(item.url, item.sourceId) {
        repo?.let {
            DetailCubit(
                repo = it,
                url = item.url,
                sourceId = item.sourceId,
                seedMalId = item.malId,
                seedType = item.type,
                seedTitle = item.title,
            )
        }
    }
    LaunchedEffect(cubit) { cubit?.load() }
    DisposableEffect(cubit) { onDispose { cubit?.close() } }

    // TMDB backdrop for an AniList anime (Dart `_loadTmdbBanner`): resolved
    // once per page and precached by [loadTmdbBanners] before it is handed
    // to the hero, so the art upgrade crossfades instead of flashing.
    // No-op for other providers and while TitleLogoService is absent.
    val tmdbBanners = remember(item.id, item.sourceId, item.url) {
        mutableStateMapOf<String, String>()
    }
    LaunchedEffect(item.id, item.sourceId, item.url) {
        loadTmdbBanners(
            items = listOf(item),
            cache = tmdbBanners,
            context = context,
            scope = scope,
            isActive = { true },
            onResolved = { id, url -> tmdbBanners[id] = url },
        )
    }

    val state = cubit?.state?.collectAsState()?.value ?: DetailState(
        status = DetailStatus.ERROR,
        error = "load_failed",
    )
    val detail = state.detail
    val isReading = (detail?.type ?: item.type) == ProviderType.MANGA ||
        (detail?.type ?: item.type) == ProviderType.NOVEL

    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2600L)
            toast = null
        }
    }

    val heroHeight = (LocalConfiguration.current.screenWidthDp * 1.25f)
        .coerceIn(380f, 560f).dp

    Box(Modifier.fillMaxSize().background(AppColors.bg)) {
        when {
            state.status == DetailStatus.LOADING && detail == null -> {
                DetailOpeningPreview(item = item, heroHeight = heroHeight, onBack = onBack)
            }
            detail == null && item.title.isNotBlank() &&
                state.cloudflareUrl == null -> {
                // Dart seed fallback (_detailFromItem): a catalogue
                // outage must not blank the page — show the tapped
                // item's own title/art/genres with a failure banner.
                Box(Modifier.fillMaxSize()) {
                    DetailBody(
                        item = item,
                        detail = seedDetailFromItem(item),
                        state = state,
                        tmdbBackdrop = tmdbBanners[item.id],
                        heroHeight = heroHeight,
                        isReading = isReading,
                        onBack = onBack,
                        onPlayEpisode = onPlayEpisode,
                        onOpenDetail = onOpenDetail,
                        onSelectSeason = { cubit?.selectSeason(it) },
                        onToggleDesc = { cubit?.toggleDesc() },
                        onRetryExtras = { cubit?.retryExtras() },
                        onRefresh = { cubit?.refresh() },
                        onRefreshNoCache = { cubit?.refresh(dropCache = false) },
                        onSetCategory = { cat ->
                            cubit?.setCategory(cat) { ok ->
                                if (!ok) toast = l10n.somethingWentWrong
                            }
                        },
                        onToast = { toast = it },
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.surface2)
                            .clickable { cubit?.load() }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "Failed to load this title · Retry",
                            style = AppText.caption.copy(color = AppColors.textPrimary),
                        )
                    }
                }
            }
            detail == null -> {
                LoadFailure(
                    item = item,
                    heroHeight = heroHeight,
                    error = state.error,
                    cloudflareUrl = state.cloudflareUrl,
                    onBack = onBack,
                    onRetry = { cubit?.load() },
                    onOpenCloudflare = { url ->
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                            )
                        }.onFailure { toast = l10n.somethingWentWrong }
                    },
                )
            }
            else -> {
                DetailBody(
                    item = item,
                    detail = detail,
                    state = state,
                    tmdbBackdrop = tmdbBanners[item.id],
                    heroHeight = heroHeight,
                    isReading = isReading,
                    onBack = onBack,
                    onPlayEpisode = onPlayEpisode,
                    onOpenDetail = onOpenDetail,
                    onSelectSeason = { cubit?.selectSeason(it) },
                    onToggleDesc = { cubit?.toggleDesc() },
                    onRetryExtras = { cubit?.retryExtras() },
                    onRefresh = { cubit?.refresh() },
                    onRefreshNoCache = { cubit?.refresh(dropCache = false) },
                    onSetCategory = { cat ->
                        cubit?.setCategory(cat) { ok ->
                            if (!ok) toast = l10n.somethingWentWrong
                        }
                    },
                    onToast = { toast = it },
                )
            }
        }
        toast?.let { message ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.surface2)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(message, style = AppText.caption.copy(color = AppColors.textPrimary))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun DetailBody(
    item: MediaItem,
    detail: MediaDetail,
    state: DetailState,
    tmdbBackdrop: String?,
    heroHeight: androidx.compose.ui.unit.Dp,
    isReading: Boolean,
    onBack: () -> Unit,
    onPlayEpisode: (MediaItem, Episode) -> Unit,
    onOpenDetail: (MediaItem) -> Unit,
    onSelectSeason: (Int) -> Unit,
    onToggleDesc: () -> Unit,
    onRetryExtras: () -> Unit,
    onRefresh: () -> Unit,
    onRefreshNoCache: () -> Unit,
    onSetCategory: (String) -> Unit,
    onToast: (String) -> Unit,
) {
    val l10n = appStrings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember(item.url) { mutableIntStateOf(0) }

    // Dart `_RetryOnce`: one quiet extras retry 1.5s after the first cycle
    // settles with nothing to show. Driven from the body (keyed on the
    // settle transition), not an invisible LazyColumn item — the item
    // version inserted/removed itself on every loading toggle and
    // re-armed whenever scroll disposed it. The cubit guards the
    // one-shot; switching to Overview later still gets the retry.
    LaunchedEffect(state.extrasSettled, tab) {
        if (state.extrasSettled && tab == 0 &&
            state.cast.isEmpty() && state.relations.isEmpty() &&
            state.seasons.isEmpty()
        ) {
            delay(1500L)
            onRetryExtras()
        }
    }

    val episodesState = rememberDetailEpisodesState()
    var downloadEpisode by remember { mutableStateOf<Episode?>(null) }
    var batchDownload by remember { mutableStateOf(false) }

    val savedItem = remember(detail, item) { detail.toMediaItem(item) }
    val myList = remember { sl.getOrNull<MyListStore>() }
    val myListRevision = myList?.revision?.collectAsState()?.value ?: 0
    val inMyList = remember(myListRevision, savedItem) {
        myList?.contains(savedItem) == true
    }

    val seasonSet = remember(detail.episodes) { seasonsOf(detail.episodes) }
    val hasMultipleSeasons = seasonSet.size > 1
    // Season pill is always shown when episodes exist (even single-season),
    // so the current season is the selected one when present, else the
    // smallest season in the data (1 when episodes report no season).
    val currentSeason = if (state.selectedSeason in seasonSet) {
        state.selectedSeason
    } else {
        seasonSet.minOrNull() ?: 1
    }
    val seasonEps = remember(detail.episodes, currentSeason, hasMultipleSeasons) {
        if (hasMultipleSeasons) episodesInSeason(detail.episodes, currentSeason)
        else detail.episodes
    }

    val resume = remember(detail.episodes, item.sourceId, item.url, isReading) {
        resumeTarget(detail, item, isReading)
    }
    val playLabel = when {
        detail.episodes.isEmpty() -> if (isReading) l10n.read else l10n.play
        resume.hasAnyMark && (isReading || detail.isFilm) -> l10n.continueLabel
        resume.hasAnyMark -> l10n.continueEpisode(
            resume.episode?.number?.toInt() ?: (resume.index + 1),
        )
        isReading -> l10n.read
        else -> l10n.play
    }
    val downloadLabel = when {
        detail.isFilm || seasonEps.isEmpty() -> l10n.download
        hasMultipleSeasons -> l10n.downloadSeasonEpisode(
            currentSeason,
            seasonEps.first().number?.toInt() ?: 1,
        )
        else -> l10n.downloadEpisodeLabel(seasonEps.first().number?.toInt() ?: 1)
    }
    val filmMeta = if (!detail.isFilm) {
        null
    } else {
        val m = detail.durationMins
        when {
            m == null || m <= 0 -> l10n.movie
            m >= 60 -> "${l10n.movie} · ${m / 60}h ${m % 60}m"
            else -> "${l10n.movie} · $m min"
        }
    }
    val sourceName = remember(item.sourceId, detail.sourceId) {
        val repo = sl.getOrNull<CatalogueRepository>()
        val id = item.sourceId.ifEmpty { detail.sourceId }
        when {
            id == ZmodeIds.SOURCE_ID -> item.savedFrom?.takeIf { it.isNotEmpty() }
                ?: repo?.displayName(id)?.takeIf { it != id }
                ?: ""
            else -> repo?.displayName(id)?.takeIf { it.isNotEmpty() }
                ?: friendlySourceId(id)
        }
    }
    val canonical = remember(item.url) { ZmodeIds.parseShow(item.url) }

    // Notify (Dart `_subscribed` / `_toggleSubscribe`).
    val subscriptionStore = remember { sl.getOrNull<SubscriptionStore>() }
    var subscribed by remember(item.sourceId, item.url) {
        mutableStateOf(
            subscriptionStore?.contains(item.sourceId, item.url) == true,
        )
    }

    fun openEpisode(ep: Episode) {
        if (!ep.available) {
            onToast(ep.unavailable ?: l10n.somethingWentWrong)
            return
        }
        onPlayEpisode(savedItem, ep)
    }

    fun openRelation(relation: MediaRelation) {
        scope.launch {
            val error = openRelatedTitle(
                title = relation.title,
                romaji = relation.romaji,
                cover = relation.cover,
                isReading = relation.isReading,
                malId = relation.malId,
                anilistId = relation.anilistId,
                tmdbId = relation.tmdbId,
                tmdbIsTv = relation.tmdbIsTv,
                sourceId = item.sourceId,
                fromReadingPage = isReading,
                onOpenDetail = onOpenDetail,
            )
            when (error) {
                "not_on_source" -> onToast(l10n.titleIsntOnThisSource(relation.title))
                "couldnt_open" -> onToast(l10n.couldntOpenTitle(relation.title))
            }
        }
    }

    fun downloadChapters(eps: List<Episode>) {
        val downloader = sl.getOrNull<ChapterDownloader>()
        if (downloader == null) {
            onToast(l10n.somethingWentWrong)
            return
        }
        val sourceId = detail.sourceId.ifEmpty { item.sourceId }
        scope.launch {
            runCatching {
                downloader.enqueueMany(
                    chapters = eps,
                    sourceId = sourceId,
                    showId = item.id,
                    showTitle = detail.title,
                    cover = detail.cover ?: item.cover,
                    mode = if (detail.type == ProviderType.NOVEL) {
                        ContentMode.NOVEL
                    } else {
                        ContentMode.MANGA
                    },
                )
            }.onSuccess { onToast(l10n.addedToDownloads) }
                .onFailure { onToast(l10n.somethingWentWrong) }
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "hero") {
            Box(Modifier.fillMaxWidth().height(heroHeight)) {
                // One chain for preview/body/failure (see heroArtFor):
                // TMDB backdrop (anime) ?? detail.banner ?? item.banner
                // ?? landscapePoster ?? poster, blanks skipped, headers
                // paired with the chosen URL.
                val heroArt = heroArtFor(item, detail, tmdbBackdrop)
                DetailHero(
                    coverUrl = heroArt.url,
                    coverHeaders = heroArt.headers,
                    title = detail.title.ifBlank { item.title },
                    modifier = Modifier.fillMaxSize(),
                )
                // Title block: bottom-centre, pad 16 sides / 10 bottom.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HeroTitleBlock(item = item, detail = detail)
                    val heroGenres = detail.genres.ifEmpty { item.genres }
                    if (heroGenres.isNotEmpty()) {
                        Text(
                            heroGenres.take(3).joinToString(" • "),
                            style = AppText.body.copy(color = AppColors.textSecondary),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    val quality = item.quality?.trim().orEmpty()
                    if (quality.isNotEmpty() || detail.isAdult) {
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (quality.isNotEmpty()) {
                                DetailMetaBadge(quality.uppercase())
                            }
                            if (detail.isAdult) DetailMetaBadge("18+")
                        }
                    }
                }
                DetailBackButton(onBack = onBack)
            }
        }
        item(key = "actions") {
            Column {
                Row(
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        DetailPlayButton(
                            label = playLabel,
                            icon = if (isReading) {
                                Icons.AutoMirrored.Rounded.MenuBook
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            loading = state.episodesLoading,
                            onPressed = if (detail.episodes.isEmpty()) {
                                null
                            } else {
                                resume.episode?.let { ep -> { openEpisode(ep) } }
                            },
                        )
                    }
                    if (!isReading) {
                        Spacer(Modifier.width(10.dp))
                        DetailDownloadButton(
                            label = downloadLabel,
                            loading = state.episodesLoading,
                            onPressed = if (detail.episodes.isEmpty()) {
                                null
                            } else {
                                {
                                    if (detail.episodes.size == 1) {
                                        downloadEpisode = detail.episodes.first()
                                    } else {
                                        batchDownload = true
                                    }
                                }
                            },
                        )
                    }
                }
                if (canonical != null) {
                    MatchLine(
                        canonical = canonical,
                        item = item,
                        detail = detail,
                        onMatchChanged = onRefreshNoCache,
                        onToast = onToast,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, top = 20.dp, end = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    DetailIconAction(
                        icon = if (inMyList) Icons.Rounded.Check else Icons.Rounded.Add,
                        label = l10n.myList,
                        tooltip = if (inMyList) l10n.removeFromMyList else l10n.addToMyList,
                        active = inMyList,
                        onTap = {
                            if (myList == null) {
                                onToast(l10n.somethingWentWrong)
                            } else {
                                scope.launch { runCatching { myList.toggle(savedItem) } }
                            }
                        },
                    )
                    if (subscribed || (!state.episodesLoading && detail.episodes.isNotEmpty())) {
                        DetailIconAction(
                            icon = if (subscribed) {
                                Icons.Rounded.NotificationsActive
                            } else {
                                Icons.Rounded.NotificationsNone
                            },
                            label = l10n.notify,
                            tooltip = when {
                                subscribed -> l10n.stopAlerts
                                isReading -> l10n.notifyOnNewChapters
                                else -> l10n.notifyOnNewEpisodes
                            },
                            active = subscribed,
                            onTap = {
                                val store = subscriptionStore
                                if (store == null) {
                                    onToast(l10n.somethingWentWrong)
                                } else if (subscribed) {
                                    store.remove(item.sourceId, item.url)
                                    subscribed = false
                                    onToast(l10n.notificationsOffFor(item.title))
                                } else {
                                    val repo = sl.getOrNull<CatalogueRepository>()
                                    val knownName = repo?.displayName(item.sourceId)
                                        ?.takeIf { it.isNotEmpty() && it != item.sourceId }
                                    store.add(
                                        Subscription(
                                            sourceId = item.sourceId,
                                            url = item.url,
                                            title = item.title.ifEmpty { detail.title },
                                            cover = item.cover,
                                            coverHeaders = item.coverHeaders,
                                            lastCount = detail.episodes.size,
                                            mode = when (detail.type) {
                                                ProviderType.NOVEL -> ContentMode.NOVEL
                                                ProviderType.MANGA -> ContentMode.MANGA
                                                else -> ContentMode.ANIME
                                            },
                                            sourceName = knownName,
                                        ),
                                    )
                                    subscribed = true
                                    onToast(
                                        if (isReading) {
                                            l10n.youllBeNotifiedOfNewChaptersFor(item.title)
                                        } else {
                                            l10n.youllBeNotifiedOfNewEpisodesFor(item.title)
                                        },
                                    )
                                }
                            },
                        )
                    }
                    DetailIconAction(
                        icon = Icons.Rounded.IosShare,
                        label = l10n.share,
                        tooltip = l10n.share,
                        onTap = {
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(
                                                Intent.EXTRA_TEXT,
                                                ShareLink.shareText(item),
                                            )
                                            putExtra(Intent.EXTRA_SUBJECT, detail.title)
                                        },
                                        l10n.share,
                                    ),
                                )
                            }.onFailure { onToast(l10n.somethingWentWrong) }
                        },
                    )
                    DetailIconAction(
                        icon = Icons.Rounded.Public,
                        label = l10n.web,
                        tooltip = l10n.openSourceSite,
                        onTap = {
                            val url = sourceWebUrl(item, canonical)
                            if (url == null) {
                                onToast(l10n.noWebPageForThisSource)
                            } else {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                                    )
                                }.onFailure { onToast(l10n.couldNotOpenSourceSite) }
                            }
                        },
                    )
                }
            }
        }
        stickyHeader(key = "tabs") {
            DetailChipTabs(
                labels = listOf(
                    l10n.overview,
                    when {
                        isReading -> l10n.chapters
                        detail.isFilm -> l10n.movie
                        else -> l10n.episodes
                    },
                ),
                selectedIndex = tab,
                onSelect = { tab = it },
                trailingLabel = l10n.watchComments,
                trailingIcon = Icons.Rounded.ChatBubbleOutline,
                // Comments feature is not ported; toast, never a fake page.
                onTrailingTap = { onToast(l10n.comingSoonShort) },
            )
        }
        if (tab == 0) {
            detailOverviewSection(
                detail = detail,
                synopsis = cleanSynopsis(detail.description).orEmpty(),
                cast = state.cast,
                relations = state.relations,
                seasons = state.seasons,
                badges = state.badges,
                extrasSettled = state.extrasSettled,
                isReading = isReading,
                sourceName = sourceName,
                descExpanded = state.descExpanded,
                onToggleDesc = onToggleDesc,
                onOpenRelation = ::openRelation,
            )
        } else {
            detailEpisodesSection(
                state = episodesState,
                loading = state.episodesLoading,
                eps = detail.episodes,
                seasonEps = seasonEps,
                hasMultipleSeasons = hasMultipleSeasons,
                seasonSet = seasonSet,
                currentSeason = currentSeason,
                onSelectSeason = onSelectSeason,
                // Franchise seasons (AniList chain) drive the pill/sheet
                // when the source episodes carry a single season — e.g.
                // "Kusuriya no Hitorigoto 3rd Season" episodes all report
                // season 1, but the franchise has Season 1/2/3. Picking
                // another season opens that season's own detail page,
                // exactly like Dart's Relations season cards.
                franchiseSeasons = state.seasons,
                onOpenFranchiseSeason = { entry ->
                    if (!entry.isCurrent) {
                        openRelation(
                            MediaRelation(
                                title = entry.title,
                                cover = entry.cover,
                                malId = entry.malId,
                                anilistId = entry.anilistId,
                            ),
                        )
                    }
                },
                coverUrl = firstNonBlank(detail.cover, item.cover),
                coverHeaders = if (!detail.cover.isNullOrBlank()) {
                    detail.coverHeaders
                } else {
                    item.coverHeaders
                },
                sourceId = item.sourceId,
                downloadSourceId = detail.sourceId.ifEmpty { item.sourceId },
                showId = item.id,
                showUrl = item.url,
                resumeEpisodeId = resume.episode?.id,
                hasAnyMark = resume.hasAnyMark,
                isReading = isReading,
                canBookmarkChapters = detail.type == ProviderType.MANGA,
                hasScheduledVideos = detail.hasScheduledVideos,
                versionPicker = if (showSubDubFor(detail)) {
                    {
                        SubDubPicker(
                            category = state.category,
                            onSelect = onSetCategory,
                        )
                    }
                } else {
                    null
                },
                onOpen = ::openEpisode,
                onRefresh = onRefresh,
                filmMeta = filmMeta,
                filmTitle = detail.title,
                onDownloadEpisode = { ep ->
                    if (isReading) downloadChapters(listOf(ep)) else downloadEpisode = ep
                },
                onBulkDownload = if (isReading) {
                    { eps -> downloadChapters(eps) }
                } else {
                    null
                },
                onToast = onToast,
            )
            item(key = "episodes_bottom") { Spacer(Modifier.height(48.dp)) }
        }
    }

    // Per-episode / single-movie download: server picker sheet.
    val epToDownload = downloadEpisode
    if (epToDownload != null) {
        val repo = sl.getOrNull<CatalogueRepository>()
        if (repo == null) {
            LaunchedEffect(epToDownload) {
                downloadEpisode = null
                onToast(l10n.somethingWentWrong)
            }
        } else {
            EpisodeDownloadSourceSheet(
                title = epToDownload.title.trim().ifEmpty { detail.title },
                category = state.category,
                episode = epToDownload,
                availableCategories = buildList {
                    if ((detail.subCount ?: 0) > 0) add("sub")
                    if ((detail.dubCount ?: 0) > 0) add("dub")
                },
                resolve = { ep -> repo.sources(ep.url, sourceId = item.sourceId) },
                resolveEpisodes = { cat ->
                    val d = repo.detail(item.url, category = cat, sourceId = item.sourceId)
                    val bySeason = linkedMapOf<Int, MutableList<Episode>>()
                    for (e in d.episodes) {
                        bySeason.getOrPut(seasonOf(e) ?: 1) { mutableListOf() }.add(e)
                    }
                    if (bySeason.isEmpty()) bySeason[1] = d.episodes.toMutableList()
                    bySeason
                },
                onChoice = { choice ->
                    downloadEpisode = null
                    val manager = sl.getOrNull<DownloadManager>()
                    if (manager == null) {
                        onToast(l10n.somethingWentWrong)
                    } else {
                        scope.launch {
                            runCatching {
                                manager.enqueueSource(
                                    sourceId = item.sourceId,
                                    showId = item.id,
                                    showTitle = detail.title,
                                    cover = detail.cover ?: item.cover,
                                    coverHeaders = detail.coverHeaders ?: item.coverHeaders,
                                    showUrl = item.url,
                                    category = choice.category,
                                    episode = choice.episode,
                                    source = choice.chosen,
                                    qualityLabel = choice.chosen.quality ?: "auto",
                                    nowMs = System.currentTimeMillis(),
                                    malId = detail.malId ?: item.malId,
                                    fallbacks = choice.all,
                                )
                            }.onSuccess { onToast(l10n.addedToDownloads) }
                                .onFailure { onToast(l10n.somethingWentWrong) }
                        }
                    }
                },
                onDismiss = { downloadEpisode = null },
            )
        }
    }
    if (batchDownload) {
        BatchDownloadSheet(
            detail = detail,
            seasonSet = seasonSet,
            hasMultipleSeasons = hasMultipleSeasons,
            initialSeason = currentSeason,
            onDismiss = { batchDownload = false },
            onDownload = { eps ->
                batchDownload = false
                val manager = sl.getOrNull<DownloadManager>()
                if (manager == null) {
                    onToast(l10n.somethingWentWrong)
                } else {
                    scope.launch {
                        runCatching {
                            manager.enqueueEpisodes(
                                sourceId = item.sourceId,
                                showId = item.id,
                                showTitle = detail.title,
                                cover = detail.cover ?: item.cover,
                                coverHeaders = detail.coverHeaders ?: item.coverHeaders,
                                showUrl = item.url,
                                category = state.category,
                                quality = "auto",
                                episodes = eps,
                                nowMs = System.currentTimeMillis(),
                                malId = detail.malId ?: item.malId,
                            )
                        }.onSuccess {
                            onToast(
                                if (eps.size == 1) {
                                    l10n.addedToDownloads
                                } else {
                                    l10n.downloadingNEpisodes(eps.size)
                                },
                            )
                        }.onFailure { onToast(l10n.somethingWentWrong) }
                    }
                }
            },
        )
    }
}

/**
 * Hero title: official logo art (max 260x72, contain) when one is known —
 * the item's own `titleLogo`, else [TitleLogoService] when registered and
 * the title-artwork toggle is on — else the title at 28sp/700 centred.
 * [MediaDetail] carries no logo field, so detail-only titles stay text.
 *
 * State is keyed by the item's url as well as id/source: two titles from
 * one source can share an id shape, and a pushed detail page must never
 * inherit the previous page's logo. A logo the service already has cached
 * seeds the first frame (no text→logo pop); a logo that fails to load
 * falls back through the service (Dart `_loadLogo(failedUrl:)`) before
 * giving up to plain text.
 */
@Composable
private fun HeroTitleBlock(item: MediaItem, detail: MediaDetail) {
    val logoKey = Triple(item.id, item.sourceId, item.url)
    var logoUrl by remember(logoKey, item.titleLogo) {
        mutableStateOf(
            if (!ThemeController.titleLogo) {
                null
            } else {
                item.titleLogo?.takeIf { it.isNotBlank() }
                    ?: sl.getOrNull<TitleLogoService>()
                        ?.let { runCatching { it.cachedLogoFor(item) }.getOrNull() }
                        ?.takeIf { it.isNotBlank() }
            },
        )
    }
    var logoFailed by remember(logoKey) { mutableStateOf(false) }
    LaunchedEffect(logoKey) {
        if (logoUrl != null || logoFailed) return@LaunchedEffect
        if (!ThemeController.titleLogo) return@LaunchedEffect
        val service = sl.getOrNull<TitleLogoService>() ?: return@LaunchedEffect
        val resolved = runCatching { service.logoFor(item) }.getOrNull()
        if (!resolved.isNullOrBlank()) logoUrl = resolved
    }
    val logo = logoUrl
    if (!logo.isNullOrBlank() && !logoFailed) {
        SizedCachedImage(
            imageUrl = logo,
            contentDescription = detail.title.ifBlank { item.title },
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .widthIn(max = 260.dp)
                .heightIn(max = 72.dp),
            error = {
                // Dart: a failed addon logo tries the TMDB fallback once,
                // then plain text.
                LaunchedEffect(logo) {
                    val service = sl.getOrNull<TitleLogoService>()
                    val fallback = service?.let {
                        runCatching { it.fallbackFor(item, logo) }.getOrNull()
                    }
                    if (!fallback.isNullOrBlank() && fallback != logo) {
                        logoUrl = fallback
                    } else {
                        logoFailed = true
                    }
                }
            },
        )
    } else {
        Text(
            detail.title.ifBlank { item.title },
            style = AppText.largeTitle.copy(fontSize = 28.sp),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Session cache for [MatchLine] resolve sweeps, keyed by canonical id.
 *
 * MatchLine lives inside a LazyColumn item: scrolling it off screen
 * disposes it, and the old code re-ran the whole source sweep (spinner,
 * progress label, pill flicker) on every scroll back. The sweep now runs
 * once per title in a retained scope — scroll disposal neither cancels
 * nor restarts it — and re-entry paints the settled result immediately.
 * Manual picks overwrite the entry so the cache never disagrees with the
 * pin the user just made.
 */
private object MatchResolveCache {
    data class Snapshot(
        val selectedId: String?,
        val matchedTitle: String?,
        val auto: Boolean,
    )

    class Entry(val deferred: Deferred<Snapshot?>) {
        var progressLabel by mutableStateOf<String?>(null)
        @Volatile var snapshot: Snapshot? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val entries = ConcurrentHashMap<String, Entry>()

    fun peek(key: String): Entry? = entries[key]

    fun resolve(
        key: String,
        block: suspend (onProgress: (String, Int, Int) -> Unit) -> Snapshot?,
    ): Entry {
        entries[key]?.let { return it }
        // Create the entry (with its deferred) BEFORE starting the sweep:
        // scope is Main.immediate, so async runs synchronously until the
        // first suspension — a block that completes without suspending
        // would touch a not-yet-assigned entry (v14 crash).
        val result = kotlinx.coroutines.CompletableDeferred<Snapshot?>()
        val entry = Entry(result)
        entries.putIfAbsent(key, entry)?.let { return it }
        scope.launch {
            val snapshot = runCatching {
                block { name, current, total ->
                    entry.progressLabel = "Auto Resolve · $name · $current/$total"
                }
            }.getOrNull()
            entry.snapshot = snapshot
            entry.progressLabel = null
            result.complete(snapshot)
        }
        return entry
    }

    /** Record a manual pick as the settled result for [key]. */
    fun put(key: String, snapshot: Snapshot) {
        val entry = Entry(
            kotlinx.coroutines.CompletableDeferred(snapshot),
        )
        entry.snapshot = snapshot
        entries[key] = entry
    }
}

/**
 * Z-Mode matched-source line (Dart `MatchLine`, phone layout): source pill
 * (margin 16,10,16,0, h52 surface2 r26), matched-title row under it with
 * "Wrong title?" on the right. State is seeded from disk exactly like
 * Dart's `_seed`, then refreshed by a [SourceMatcher.resolve] sweep.
 * Picking a source pins this title to it; "Wrong title?" searches the
 * selected source and pins the picked result.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MatchLine(
    canonical: ZCanonical,
    item: MediaItem,
    detail: MediaDetail,
    onMatchChanged: () -> Unit,
    onToast: (String) -> Unit,
) {
    val l10n = appStrings()
    val scope = rememberCoroutineScope()
    val repo = remember { sl.getOrNull<CatalogueRepository>() }
    val store = remember { sl.getOrNull<MatchStore>() }
    val matcher = remember { sl.getOrNull<SourceMatcher>() }
    val sources = remember(repo) { repo?.loadedSources.orEmpty() }

    // Seed from the session cache when this title already resolved (scroll
    // back, page re-open): the pill paints settled, no sweep, no spinner.
    val cachedEntry = remember(canonical) { MatchResolveCache.peek(canonical.key) }
    val cachedSnapshot = cachedEntry?.snapshot
    var selectedId by remember(canonical) {
        mutableStateOf(cachedSnapshot?.selectedId)
    }
    var matchedTitle by remember(canonical) {
        mutableStateOf(cachedSnapshot?.matchedTitle)
    }
    var auto by remember(canonical) { mutableStateOf(cachedSnapshot?.auto ?: true) }
    var loading by remember(canonical) {
        mutableStateOf(cachedEntry != null && cachedSnapshot == null)
    }
    var seeded by remember(canonical) { mutableStateOf(cachedSnapshot != null) }
    var sourceSheet by remember { mutableStateOf(false) }
    var wrongTitleSheet by remember { mutableStateOf(false) }

    val aliases = remember(detail) {
        buildList {
            detail.englishTitle?.let { add(it) }
            detail.nativeTitle?.let { add(it) }
            addAll(detail.synonyms)
        }
    }

    fun applySeed() {
        if (store == null || matcher == null) return
        val selected = matcher.sourceForTitle(canonical)
        if (selected == null) {
            auto = true
            val played = store.lastPlayed(canonical)
            val ordered = sources.sortedByDescending { it.id == played }
            val hit = ordered.firstNotNullOfOrNull { s ->
                store.get(canonical, s.id)?.let { s.id to it }
            }
            selectedId = hit?.first
            matchedTitle = hit?.second?.showTitle
        } else {
            auto = false
            selectedId = selected
            matchedTitle = store.get(canonical, selected)?.showTitle
        }
    }

    // The sweep itself is cached per title (see MatchResolveCache): this
    // effect only seeds from disk once, then awaits the shared result.
    // Scrolling away disposes the effect, not the sweep.
    var resolveEntry by remember(canonical) {
        mutableStateOf(cachedEntry)
    }
    val progressLabel = resolveEntry?.progressLabel
    LaunchedEffect(canonical, detail.title) {
        if (!seeded) {
            applySeed()
            seeded = true
        }
        val m = matcher ?: return@LaunchedEffect
        if (sources.isEmpty()) return@LaunchedEffect
        val entry = MatchResolveCache.resolve(canonical.key) { onProgress ->
            val match = m.resolve(
                canonical,
                title = detail.title,
                altTitle = detail.englishTitle,
                metadataAliases = aliases,
                malId = detail.malId,
                onProgress = onProgress,
            )
            val isAuto = m.sourceForTitle(canonical) == null
            val selected = if (isAuto) match?.sourceId else m.sourceForTitle(canonical)
            MatchResolveCache.Snapshot(
                selectedId = selected,
                matchedTitle = match?.showTitle
                    ?: selected?.let { store?.get(canonical, it)?.showTitle },
                auto = isAuto,
            )
        }
        resolveEntry = entry
        if (entry.snapshot == null) loading = true
        val snapshot = entry.deferred.await()
        loading = false
        if (snapshot != null) {
            auto = snapshot.auto
            selectedId = snapshot.selectedId
            matchedTitle = snapshot.matchedTitle
        }
    }

    if (sources.isEmpty()) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(l10n.noSourcesInstalled, style = AppText.caption)
        }
        return
    }

    val selectedName = selectedId?.let { id ->
        sources.firstOrNull { it.id == id }?.name
            ?: repo?.displayName(id)?.takeIf { it.isNotEmpty() && it != id }
            ?: friendlySourceId(id)
    }
    val labelText = when {
        loading && selectedId == null && auto -> progressLabel ?: "Auto Resolve"
        auto -> "Auto Resolve"
        selectedId == null -> l10n.checkedTopSources
        else -> selectedName.orEmpty()
    }

    Column(
        modifier = Modifier.padding(start = 16.dp, top = 10.dp, end = 16.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(AppColors.surface2)
                .clickable { sourceSheet = true }
                .padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading && selectedId == null && auto) {
                CircularProgressIndicator(
                    modifier = Modifier.size(17.dp),
                    color = AppColors.accent,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
            } else {
                Icon(
                    if (auto) Icons.Rounded.AutoAwesome else Icons.Rounded.Dns,
                    contentDescription = null,
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                labelText,
                style = AppText.button.copy(
                    color = if (!auto && selectedId == null) {
                        AppColors.textTertiary
                    } else {
                        AppColors.textPrimary
                    },
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (auto && selectedName != null && !loading) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "($selectedName)",
                    style = AppText.button.copy(
                        fontSize = 14.sp,
                        color = AppColors.textTertiary,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = AppColors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        if (selectedId != null) {
            Row(
                modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when {
                        loading -> ""
                        !matchedTitle.isNullOrEmpty() -> matchedTitle.orEmpty()
                        else -> l10n.noEpisodesAvailableFromThisSource
                    },
                    style = AppText.caption.copy(color = AppColors.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    l10n.wrongTitle,
                    style = AppText.caption.copy(color = AppColors.accent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { wrongTitleSheet = true }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (sourceSheet) {
        ModalBottomSheet(
            onDismissRequest = { sourceSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AppColors.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            dragHandle = null,
        ) {
            Column {
                SheetHandle()
                Text(
                    l10n.selectSource,
                    style = AppText.title,
                    modifier = Modifier.padding(
                        start = 20.dp, top = 8.dp, end = 20.dp, bottom = 12.dp,
                    ),
                )
                LazyColumn(
                    modifier = Modifier.heightIn(max = 480.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    item(key = "auto") {
                        SourcePickRow(
                            label = "Auto Resolve",
                            selected = auto,
                            onTap = {
                                sourceSheet = false
                                scope.launch {
                                    loading = true
                                    matcher?.clearAuto(canonical)
                                    val match = matcher?.let {
                                        runCatching {
                                            it.resolve(
                                                canonical,
                                                title = detail.title,
                                                altTitle = detail.englishTitle,
                                                metadataAliases = aliases,
                                                malId = detail.malId,
                                            )
                                        }.getOrNull()
                                    }
                                    loading = false
                                    auto = true
                                    selectedId = match?.sourceId
                                    matchedTitle = match?.showTitle
                                    MatchResolveCache.put(
                                        canonical.key,
                                        MatchResolveCache.Snapshot(
                                            selectedId, matchedTitle, auto = true,
                                        ),
                                    )
                                    onMatchChanged()
                                }
                            },
                        )
                    }
                    items(sources, key = { it.id }) { source ->
                        SourcePickRow(
                            label = source.name,
                            selected = !auto && selectedId == source.id,
                            onTap = {
                                sourceSheet = false
                                if (!auto && selectedId == source.id) return@SourcePickRow
                                scope.launch {
                                    loading = true
                                    selectedId = source.id
                                    auto = false
                                    val match = matcher?.let {
                                        runCatching {
                                            it.pinTitleToSource(
                                                canonical,
                                                source.id,
                                                title = detail.title,
                                                altTitle = detail.englishTitle,
                                                metadataAliases = aliases,
                                                malId = detail.malId,
                                            )
                                        }.getOrNull()
                                    }
                                    loading = false
                                    matchedTitle = match?.showTitle
                                    MatchResolveCache.put(
                                        canonical.key,
                                        MatchResolveCache.Snapshot(
                                            selectedId, matchedTitle, auto = false,
                                        ),
                                    )
                                    onMatchChanged()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    val wrongSourceId = selectedId
    if (wrongTitleSheet && wrongSourceId != null && repo != null) {
        WrongTitleSheet(
            initialQuery = detail.title,
            sourceId = wrongSourceId,
            search = { query -> repo.search(query, sourceId = wrongSourceId) },
            onDismiss = { wrongTitleSheet = false },
            onPick = { picked ->
                wrongTitleSheet = false
                val pinned = matcher?.pinManual(canonical, picked)
                auto = false
                selectedId = pinned?.sourceId ?: wrongSourceId
                matchedTitle = pinned?.showTitle ?: picked.title
                MatchResolveCache.put(
                    canonical.key,
                    MatchResolveCache.Snapshot(selectedId, matchedTitle, auto = false),
                )
                onMatchChanged()
                onToast(
                    l10n.matchSaved(
                        repo.displayName(picked.sourceId)
                            .takeIf { it.isNotEmpty() } ?: picked.sourceId,
                    ),
                )
            },
        )
    }
}

@Composable
private fun SheetHandle() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .padding(top = 10.dp, bottom = 6.dp)
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(AppColors.textTertiary),
        )
    }
}

@Composable
private fun SourcePickRow(label: String, selected: Boolean, onTap: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onTap() }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = AppText.body.copy(
                color = if (selected) AppColors.textPrimary else AppColors.textSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = AppColors.accent,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * "Wrong title?" search sheet: search the selected source, pin the result.
 * Simplified from Dart's `wrong_title_sheet.dart` (no alias retry UI), but
 * the search and pin are the real core operations.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WrongTitleSheet(
    initialQuery: String,
    sourceId: String,
    search: suspend (String) -> List<MediaItem>,
    onDismiss: () -> Unit,
    onPick: (MediaItem) -> Unit,
) {
    val l10n = appStrings()
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<MediaItem>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var submitted by remember { mutableIntStateOf(0) }
    LaunchedEffect(submitted) {
        searching = true
        results = runCatching { search(query.trim()) }.getOrNull() ?: emptyList()
        searching = false
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(Modifier.padding(bottom = 16.dp)) {
            SheetHandle()
            Text(
                l10n.wrongTitleChangeMatch,
                style = AppText.title,
                modifier = Modifier.padding(
                    start = 20.dp, top = 8.dp, end = 20.dp, bottom = 12.dp,
                ),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = l10n.clear)
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                shape = RoundedCornerShape(14.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { submitted++ }) {
                    Text(l10n.search, color = AppColors.accent)
                }
            }
            when {
                searching -> Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        color = AppColors.accent,
                        strokeWidth = 2.4.dp,
                    )
                }
                results.isNullOrEmpty() -> Text(
                    l10n.noEpisodesAvailableFromThisSource,
                    style = AppText.body,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
                else -> LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(results.orEmpty(), key = { "${it.sourceId}|${it.url}" }) { result ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(result) }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(width = 44.dp, height = 62.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AppColors.surface2),
                            ) {
                                if (!result.cover.isNullOrEmpty()) {
                                    SizedCachedImage(
                                        imageUrl = result.cover,
                                        contentDescription = result.title,
                                        headers = result.coverHeaders,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Text(
                                result.title,
                                style = AppText.body.copy(color = AppColors.textPrimary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            @Suppress("UNUSED_EXPRESSION") sourceId
        }
    }
}

/**
 * Batch download sheet (simplified from Dart `_DownloadSheet`): season
 * chips when multi-season, tappable episode selection, one Download
 * action queuing through [DownloadManager.enqueueEpisodes].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchDownloadSheet(
    detail: MediaDetail,
    seasonSet: Set<Int>,
    hasMultipleSeasons: Boolean,
    initialSeason: Int,
    onDismiss: () -> Unit,
    onDownload: (List<Episode>) -> Unit,
) {
    val l10n = appStrings()
    var season by remember { mutableIntStateOf(initialSeason) }
    val seasonEps = remember(detail.episodes, season, hasMultipleSeasons) {
        if (hasMultipleSeasons) episodesInSeason(detail.episodes, season)
        else detail.episodes
    }
    var selectedIds by remember(season) {
        mutableStateOf(seasonEps.map { it.id }.toSet())
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(Modifier.padding(bottom = 20.dp)) {
            SheetHandle()
            Text(
                l10n.downloadEpisodes,
                style = AppText.title,
                modifier = Modifier.padding(
                    start = 20.dp, top = 8.dp, end = 20.dp, bottom = 4.dp,
                ),
            )
            Text(
                detail.title,
                style = AppText.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            if (hasMultipleSeasons) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, top = 14.dp, end = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    seasonSet.sorted().forEach { s ->
                        val on = s == season
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (on) AppColors.accent else AppColors.surface2,
                                )
                                .clickable { season = s }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                l10n.seasonNumber(s),
                                style = AppText.caption.copy(
                                    color = if (on) {
                                        Color.White
                                    } else {
                                        AppColors.textSecondary
                                    },
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                    }
                }
            }
            LazyColumn(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .padding(top = 10.dp),
            ) {
                items(seasonEps, key = { it.id }) { ep ->
                    val selected = ep.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedIds = if (selected) {
                                    selectedIds - ep.id
                                } else {
                                    selectedIds + ep.id
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) {
                                        AppColors.accent
                                    } else {
                                        AppColors.surface2
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            ep.title.ifEmpty {
                                l10n.episodeLabel(ep.number?.toInt() ?: 0)
                            },
                            style = AppText.body.copy(color = AppColors.textPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            val chosen = seasonEps.filter { it.id in selectedIds }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 14.dp, end = 20.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        if (chosen.isEmpty()) AppColors.surface2 else Color.White,
                    )
                    .clickable(enabled = chosen.isNotEmpty()) { onDownload(chosen) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    l10n.download,
                    style = AppText.button.copy(
                        color = if (chosen.isEmpty()) {
                            AppColors.textTertiary
                        } else {
                            Color.Black
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun SubDubPicker(category: String, onSelect: (String) -> Unit) {
    val l10n = appStrings()
    Row(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(AppColors.surface2)
            .padding(3.dp),
    ) {
        listOf("sub" to l10n.sub, "dub" to l10n.dub).forEach { (value, label) ->
            val on = category == value
            Box(
                Modifier
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (on) AppColors.accentSoft else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    label,
                    style = AppText.caption.copy(
                        color = if (on) AppColors.accent else AppColors.textSecondary,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

/** Dart `_detailFromItem`: seed detail from the tapped listing item. */
private fun seedDetailFromItem(item: MediaItem): MediaDetail = MediaDetail(
    id = item.id,
    title = item.title,
    englishTitle = item.englishTitle,
    cover = item.cover,
    coverHeaders = item.coverHeaders,
    banner = item.banner,
    url = item.url,
    genres = item.genres,
    status = item.status ?: MediaStatus.UNKNOWN,
    type = item.type,
    sourceId = item.sourceId,
    malId = item.malId,
    tmdbId = item.tmdbId,
    tmdbIsTv = item.tmdbIsTv,
    imdbId = item.imdbId,
    score = item.score,
    isAdult = item.isAdult,
)

/** Failure banner over the tapped art (Dart `_LoadFailureBanner`). */
@Composable
private fun LoadFailure(
    item: MediaItem,
    heroHeight: androidx.compose.ui.unit.Dp,
    error: String?,
    cloudflareUrl: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenCloudflare: (String) -> Unit,
) {
    val l10n = appStrings()
    var solving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(heroHeight * 0.55f)) {
            val heroArt = heroArtFor(item)
            DetailHero(
                coverUrl = heroArt.url,
                coverHeaders = heroArt.headers,
                title = item.title,
                modifier = Modifier.fillMaxSize(),
            )
            DetailBackButton(onBack = onBack)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (cloudflareUrl != null) {
                val orange = Color(0xFFF48120)
                Box(
                    Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(orange.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = orange,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    // Dart hard-codes this heading; no appStrings field exists
                    // yet (reported for the coordinator to add).
                    "This source is protected by Cloudflare",
                    style = AppText.headline.copy(fontSize = 18.sp),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Complete the Cloudflare check once and this title will " +
                        "load normally from then on.",
                    style = AppText.body,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = {
                        solving = true
                        onOpenCloudflare(cloudflareUrl)
                        solving = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = orange,
                        contentColor = Color.White,
                    ),
                ) {
                    if (solving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(l10n.solveCloudflare)
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRetry) { Text(l10n.retry) }
            } else {
                val message = when {
                    error == "offline" -> "${l10n.offlineTitle}\n${l10n.offlineBody}"
                    error?.startsWith("rate_limited:") == true ->
                        l10n.providerNeedsBreatherBody(
                            error.substringAfter("rate_limited:"),
                        )
                    else -> l10n.failedToLoadThisTitle
                }
                Text(message, style = AppText.body)
                Spacer(Modifier.height(20.dp))
                Button(onClick = onRetry) { Text(l10n.retry) }
            }
        }
    }
}

private data class ResumeTarget(
    val episode: Episode?,
    val index: Int,
    val hasAnyMark: Boolean,
)

/**
 * Where Play lands: Dart `_resumeIndex` — the highest marked episode, or
 * the next one when that mark is finished. Reading uses its own store.
 */
private fun resumeTarget(
    detail: MediaDetail,
    item: MediaItem,
    isReading: Boolean,
): ResumeTarget {
    val eps = detail.episodes
    if (eps.isEmpty()) return ResumeTarget(null, -1, hasAnyMark = false)
    if (isReading) {
        val store = sl.getOrNull<ReadStore>()
            ?: return ResumeTarget(eps.first(), 0, hasAnyMark = false)
        val source = detail.sourceId.ifEmpty { item.sourceId }
        var highestMarked = -1
        eps.forEachIndexed { i, ep ->
            if (store.get(source, item.id, ep.id) != null) highestMarked = i
        }
        if (highestMarked < 0) return ResumeTarget(eps.first(), 0, hasAnyMark = false)
        val idx = if (store.finished(source, item.id, eps[highestMarked].id)) {
            minOf(highestMarked + 1, eps.lastIndex)
        } else {
            highestMarked
        }
        return ResumeTarget(eps[idx], idx, hasAnyMark = true)
    }
    val store = sl.getOrNull<ResumeStore>()
        ?: return ResumeTarget(eps.first(), 0, hasAnyMark = false)
    var highestMarked = -1
    eps.forEachIndexed { i, ep ->
        if (store.get(item.sourceId, item.url, ep.id) != null) highestMarked = i
    }
    if (highestMarked < 0) return ResumeTarget(eps.first(), 0, hasAnyMark = false)
    val mark = store.get(item.sourceId, item.url, eps[highestMarked].id)
    val idx = if (mark?.finished == true) {
        minOf(highestMarked + 1, eps.lastIndex)
    } else {
        highestMarked
    }
    return ResumeTarget(eps[idx], idx, hasAnyMark = true)
}

/** The item My List stores / the player callback receives for this detail. */
private fun MediaDetail.toMediaItem(fallback: MediaItem): MediaItem = MediaItem(
    id = id.ifEmpty { fallback.id },
    title = title.ifEmpty { fallback.title },
    englishTitle = englishTitle ?: fallback.englishTitle,
    cover = firstNonBlank(cover, fallback.cover),
    coverHeaders = if (!cover.isNullOrBlank()) coverHeaders else fallback.coverHeaders,
    banner = firstNonBlank(banner, fallback.banner),
    titleLogo = fallback.titleLogo,
    url = url.ifEmpty { fallback.url },
    type = type,
    sourceId = fallback.sourceId.ifEmpty { sourceId },
    quality = fallback.quality,
    malId = malId ?: fallback.malId,
    anilistId = fallback.anilistId,
    tmdbId = tmdbId ?: fallback.tmdbId,
    tmdbIsTv = tmdbIsTv,
    imdbId = imdbId ?: fallback.imdbId,
    savedFrom = fallback.savedFrom,
    genres = genres.ifEmpty { fallback.genres },
    status = status,
    score = score ?: fallback.score,
    isAdult = isAdult,
)

/**
 * Best-effort web URL for the title: absolute item URLs pass through; a
 * Z-Mode title opens its matched source page when that is absolute.
 * (Relative Aniyomi paths need the source base URL, which
 * [CatalogueRepository] does not expose — those toast instead.)
 */
private fun sourceWebUrl(item: MediaItem, canonical: ZCanonical?): String? {
    val url = item.url.trim()
    if (url.startsWith("http://") || url.startsWith("https://")) return url
    if (canonical != null) {
        val match = sl.getOrNull<MatchStore>()?.bestFor(canonical)
        val showUrl = match?.showUrl?.trim().orEmpty()
        if (showUrl.startsWith("http://") || showUrl.startsWith("https://")) {
            return showUrl
        }
    }
    return null
}

/**
 * Last-resort friendly name for a sourceId: drop `cs:`/`ani:` prefixes and
 * the `@version@tag` suffix so the screen never shows "cs:X@31".
 */
private fun friendlySourceId(sourceId: String): String {
    var s = when {
        sourceId.startsWith("cs:") -> sourceId.substring(3)
        sourceId.startsWith("ani:") -> sourceId.substring(4)
        else -> sourceId
    }
    val at = s.indexOf('@')
    if (at > 0) s = s.substring(0, at)
    return s
}
