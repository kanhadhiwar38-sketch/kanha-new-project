/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/source_switcher.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.aniyomi.AniyomiProvider
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.hive.SourceIconStore
import com.example.core.i18n.defaultSourceLangs
import com.example.core.i18n.visibleInstalledSources
import com.example.core.lnreader.LnReaderManager
import com.example.core.mangayomi.MangayomiContentType
import com.example.core.mangayomi.MangayomiManager
import com.example.core.mangayomi.mangayomiContentTypeOf
import com.example.core.mihon.MihonManager
import com.example.core.mode.ContentMode
import com.example.core.mode.ContentModeCubit
import com.example.core.models.ProviderType
import com.example.core.nuvio.isNuvioId
import com.example.core.playback.PinnedSources
import com.example.core.playback.PlaybackPrefs
import com.example.core.prefs.AnimeLangPrefs
import com.example.core.prefs.MangaLangPrefs
import com.example.core.prefs.MangayomiLangPrefs
import com.example.core.provider.AniyomiManager
import com.example.core.provider.CloudStreamManager
import com.example.core.provider.CloudStreamProvider
import com.example.core.provider.ProviderRegistry
import com.example.core.repository.BaseProviderBridge
import com.example.core.repository.SourceRepositoryHooks
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.tv.TvListFocusable
import com.example.core.zmode.ZKind
import com.example.core.zmode.ZModePrefs
import com.example.core.zmode.ZModeUiHooks
import com.example.core.zmode.ZmodeIds
import com.example.core.zmode.browseKindFor
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale

private const val TAG = "SourceSwitcher"

/** A single row inside a [SourceBuckets] list. */
data class SourcePickerRow(
    val id: String,
    val label: String,
    val repo: String? = null,
    val icon: String? = null,
)

/** Installed-and-enabled sources bucketed by category. */
data class SourceBuckets(
    val anime: List<SourcePickerRow> = emptyList(),
    val movies: List<SourcePickerRow> = emptyList(),
    val nsfw: List<SourcePickerRow> = emptyList(),
    val manga: List<SourcePickerRow> = emptyList(),
    val novel: List<SourcePickerRow> = emptyList(),
)

data class SourceEcosystemTab(
    val title: String,
    val rows: List<SourcePickerRow>,
)

private fun repoLabelFromUrl(repoUrl: String?): String? {
    if (repoUrl.isNullOrEmpty() || repoUrl.startsWith("bundled://")) return null
    return try {
        val u = URI(repoUrl)
        val segs = (u.path ?: "").split('/').filter { it.isNotEmpty() }
        val host = u.host.orEmpty()
        if (host.contains("github")) {
            when {
                segs.size >= 2 -> segs[1]
                segs.isNotEmpty() -> segs.first()
                else -> host.ifEmpty { null }
            }
        } else {
            host.ifEmpty { null }
        }
    } catch (_: Throwable) {
        null
    }
}

/** A row's own name with its ecosystem tag ("CS · ", "Ani · ") taken off. */
fun sourceRowName(label: String): String {
    val i = label.indexOf("· ")
    return (if (i == -1) label else label.substring(i + 2)).trim()
}

/** `sourceId -> icon URL` for every loaded CloudStream source. */
fun cloudStreamIconUrls(): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    try {
        val mgr = sl.getOrNull<CloudStreamManager>() ?: return out
        for (g in mgr.repoGroups) {
            for (s in g.sources) {
                val internalName = s.sourcePlugin?.split('@')?.firstOrNull() ?: continue
                for (p in g.catalog) {
                    if (p.internalName == internalName && !p.iconUrl.isNullOrEmpty()) {
                        out[s.sourceId] = p.iconUrl
                        break
                    }
                }
            }
        }
    } catch (_: Throwable) {
        // Cosmetic.
    }
    return out
}

/**
 * Buckets installed + enabled providers across JS, CloudStream, Aniyomi,
 * Mihon, LNReader, and Mangayomi.
 */
fun categorizedSources(): SourceBuckets {
    val reg = sl.getOrNull<ProviderRegistry>()
    val prefs = sl.getOrNull<PlaybackPrefs>()
    val nsfwEnabled = prefs?.nsfwSources ?: false
    val anime = mutableListOf<SourcePickerRow>()
    val movies = mutableListOf<SourcePickerRow>()
    val nsfw = mutableListOf<SourcePickerRow>()
    val manga = mutableListOf<SourcePickerRow>()
    val novel = mutableListOf<SourcePickerRow>()

    val typeMap = reg?.manifestMapsOf()?.types ?: emptyMap()
    val logoMap = reg?.manifestMapsOf()?.logos ?: emptyMap()
    val nsfwIds = reg?.nsfwSourceIds() ?: emptySet()

    if (reg != null) {
        val enabled = reg.getAll().filter { it.enabled }.sortedBy {
            sourceRowName(it.displayName.ifEmpty { it.name }).lowercase(Locale.ROOT)
        }
        for (e in enabled) {
            val base = e.displayName.ifEmpty { e.name }
            val repo = repoLabelFromUrl(e.originRepoUrl)
            val id = e.name
            val logo = logoMap[id] ?: e.logoUrl
            val row = SourcePickerRow(
                id = id,
                label = base,
                repo = repo,
                icon = logo.ifEmpty { null },
            )
            if (id in nsfwIds) {
                if (nsfwEnabled) nsfw.add(row)
                continue
            }
            if (typeMap[id] == "anime") {
                anime.add(row)
            } else {
                movies.add(row)
            }
            when (typeOfFromMap(id, typeMap)) {
                ProviderType.MANGA -> manga.add(row)
                ProviderType.NOVEL -> novel.add(row)
                ProviderType.ANIME, ProviderType.MOVIE -> Unit
            }
        }
    }

    val mgr = sl.getOrNull<CloudStreamManager>()
    if (mgr != null) {
        val csRepoById = HashMap<String, String>()
        val iconById = cloudStreamIconUrls()
        try {
            for (g in mgr.repoGroups) {
                if (g.name.isEmpty()) continue
                for (s in g.sources) {
                    csRepoById[s.sourceId] = g.name
                }
            }
        } catch (_: Throwable) {
        }
        for (p in mgr.enabled) {
            val csRow = SourcePickerRow(
                id = p.sourceId,
                label = "CS · ${p.displayName}",
                repo = csRepoById[p.sourceId],
                icon = iconById[p.sourceId],
            )
            if (p.providerType == ProviderType.ANIME) {
                anime.add(csRow)
            } else {
                movies.add(csRow)
            }
        }
    }

    val aniMgr = sl.getOrNull<AniyomiManager>()
    if (aniMgr != null) {
        val showNsfwAni = prefs?.showNsfwAniyomi ?: false
        val aniLangs = sl.getOrNull<AnimeLangPrefs>()?.let { it.enabled ?: defaultSourceLangs() }
        var aniSources = aniMgr.all.filter { p ->
            p !is BaseProviderBridge || SourceRepositoryHooks.aniyomiNsfwVisible(p, showNsfwAni)
        }
        if (aniLangs != null) {
            aniSources = visibleInstalledSources(
                items = aniSources,
                enabled = aniLangs,
                pkgOf = { p -> if (p is AniyomiProvider) p.info.pkg else p.sourceId },
                langOf = { p -> if (p is AniyomiProvider) p.info.lang else "" },
            )
        }
        for (p in aniSources) {
            anime.add(
                SourcePickerRow(
                    id = p.sourceId,
                    label = "Ani · ${p.displayName}",
                    repo = "Aniyomi",
                    icon = if (p is AniyomiProvider) SourceIconStore.urlFor(p.pkg) else null,
                ),
            )
        }
    }

    val mihonMgr = sl.getOrNull<MihonManager>()
    if (mihonMgr != null) {
        val langs = sl.getOrNull<MangaLangPrefs>()?.let { it.enabled ?: defaultSourceLangs() }
        var mihonSources = mihonMgr.all.filter { !(it.info.nsfw && !nsfwEnabled) }
        if (langs != null) {
            mihonSources = visibleInstalledSources(
                items = mihonSources,
                enabled = langs,
                pkgOf = { it.pkg },
                langOf = { it.info.lang },
            )
        }
        for (p in mihonSources) {
            val lang = p.info.lang
            manga.add(
                SourcePickerRow(
                    id = p.sourceId,
                    label = "Mihon · ${p.displayName}",
                    repo = if (lang.isNotEmpty()) "Mihon · $lang" else "Mihon",
                    icon = SourceIconStore.urlFor(p.pkg),
                ),
            )
        }
    }

    val lnrMgr = sl.getOrNull<LnReaderManager>()
    if (lnrMgr != null) {
        for (p in lnrMgr.installedSources) {
            val pluginId = if (p.id.startsWith("lnr:")) p.id.substring(4) else p.id
            val icon = lnrMgr.metaFor(pluginId)?.iconUrl
            novel.add(
                SourcePickerRow(
                    id = p.id,
                    label = "LNReader · ${p.name}",
                    repo = "LNReader",
                    icon = if (!icon.isNullOrEmpty()) icon else null,
                ),
            )
        }
    }

    val mgMgr = sl.getOrNull<MangayomiManager>()
    if (mgMgr != null) {
        var mgSources = mgMgr.all.filter { !it.source.isNsfw || nsfwEnabled }
        val mgLangs = sl.getOrNull<MangayomiLangPrefs>()?.let { it.enabled ?: defaultSourceLangs() }
        if (mgLangs != null) {
            mgSources = visibleInstalledSources(
                items = mgSources,
                enabled = mgLangs,
                pkgOf = { it.source.name },
                langOf = { it.source.language },
            )
        }
        for (p in mgSources) {
            val src = p.source
            val mgRow = SourcePickerRow(
                id = p.sourceId,
                label = "MG · ${p.displayName}",
                repo = "Mangayomi · ${src.language}",
                icon = src.iconUrl?.toString(),
            )
            when (p.type) {
                ProviderType.ANIME -> anime.add(mgRow)
                ProviderType.MOVIE -> movies.add(mgRow)
                ProviderType.MANGA -> manga.add(mgRow)
                ProviderType.NOVEL -> novel.add(mgRow)
            }
        }
    }

    val byRowLabel = Comparator<SourcePickerRow> { a, b ->
        sourceRowName(a.label).lowercase(Locale.ROOT)
            .compareTo(sourceRowName(b.label).lowercase(Locale.ROOT))
    }
    anime.sortWith(byRowLabel)
    movies.sortWith(byRowLabel)
    manga.sortWith(byRowLabel)
    novel.sortWith(byRowLabel)

    return SourceBuckets(
        anime = anime,
        movies = movies,
        nsfw = nsfw,
        manga = manga,
        novel = novel,
    )
}

/** Wires [ZModeUiHooks.categorizedSourceIds] to [categorizedSources]. */
fun bindZModeSourceHooks() {
    ZModeUiHooks.categorizedSourceIds = {
        val b = categorizedSources()
        b.anime.map { it.id }.toSet() to b.movies.map { it.id }.toSet()
    }
}

/** Best-effort [ProviderType] for [id]. */
fun sourceTypeOf(id: String): ProviderType {
    if (id == ZmodeIds.SOURCE_ID) {
        val mode = sl.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME
        return when (browseKindFor(mode, ZModePrefs.streamKind)) {
            ZKind.MANGA -> ProviderType.MANGA
            ZKind.NOVEL -> ProviderType.NOVEL
            ZKind.ANIME, ZKind.MOVIE, ZKind.TV -> ProviderType.ANIME
        }
    }
    if (id.startsWith("cs:")) {
        val p = sl.getOrNull<CloudStreamManager>()?.get(id) as? CloudStreamProvider
        return p?.providerType ?: ProviderType.ANIME
    }
    if (id.startsWith("lnr:")) return ProviderType.NOVEL
    if (id.startsWith("mihon:")) return ProviderType.MANGA
    if (id.startsWith("mg:")) {
        return when (mangayomiContentTypeOf(id)) {
            MangayomiContentType.MANGA -> ProviderType.MANGA
            MangayomiContentType.VIDEO -> ProviderType.ANIME
            MangayomiContentType.NOVEL -> ProviderType.NOVEL
            null -> ProviderType.ANIME
        }
    }
    if (id.startsWith("ani:")) return ProviderType.ANIME
    val t = sl.getOrNull<ProviderRegistry>()?.typeOf(id) ?: return ProviderType.ANIME
    return ProviderType.fromWire(t)
}

private fun typeOfFromMap(id: String, typeMap: Map<String, String>): ProviderType {
    if (id.startsWith("cs:")) {
        val p = sl.getOrNull<CloudStreamManager>()?.get(id) as? CloudStreamProvider
        return p?.providerType ?: ProviderType.ANIME
    }
    if (id.startsWith("lnr:")) return ProviderType.NOVEL
    if (id.startsWith("mihon:")) return ProviderType.MANGA
    if (id.startsWith("mg:")) {
        return when (mangayomiContentTypeOf(id)) {
            MangayomiContentType.MANGA -> ProviderType.MANGA
            MangayomiContentType.VIDEO -> ProviderType.ANIME
            MangayomiContentType.NOVEL -> ProviderType.NOVEL
            null -> ProviderType.ANIME
        }
    }
    if (id.startsWith("ani:")) return ProviderType.ANIME
    val t = typeMap[id] ?: return ProviderType.ANIME
    return ProviderType.fromWire(t)
}

/** Splits video rows by ecosystem, dropping empty tabs. */
fun ecosystemTabs(rows: List<SourcePickerRow>): List<SourceEcosystemTab> {
    fun isCs(id: String) = id.startsWith("cs:")
    fun isAni(id: String) = id.startsWith("ani:")
    fun isMg(id: String) = id.startsWith("mg:")

    val zangetsu = rows.filter { !isCs(it.id) && !isAni(it.id) && !isMg(it.id) && !isNuvioId(it.id) }
    val cs = rows.filter { isCs(it.id) }
    val ani = rows.filter { isAni(it.id) }
    val mangayomi = rows.filter { isMg(it.id) }
    val nuvio = rows.filter { isNuvioId(it.id) }

    return buildList {
        if (zangetsu.isNotEmpty()) add(SourceEcosystemTab("Zangetsu", zangetsu))
        if (cs.isNotEmpty()) add(SourceEcosystemTab("CloudStream", cs))
        if (ani.isNotEmpty()) add(SourceEcosystemTab("Aniyomi", ani))
        if (mangayomi.isNotEmpty()) add(SourceEcosystemTab("Mangayomi", mangayomi))
        if (nuvio.isNotEmpty()) add(SourceEcosystemTab("Nuvio Plugins", nuvio))
    }
}

fun filterBucketsForMode(buckets: SourceBuckets, mode: ContentMode): SourceBuckets {
    val typeMap = sl.getOrNull<ProviderRegistry>()?.typeMapOf() ?: emptyMap()
    fun filter(rows: List<SourcePickerRow>): List<SourcePickerRow> =
        rows.filter { mode.matchesProvider(typeOfFromMap(it.id, typeMap)) }
    return SourceBuckets(
        anime = filter(buckets.anime),
        movies = filter(buckets.movies),
        nsfw = filter(buckets.nsfw),
        manga = filter(buckets.manga),
        novel = filter(buckets.novel),
    )
}

fun hasReadingSourcesFor(mode: ContentMode): Boolean {
    if (!mode.isReading) return false
    val b = categorizedSources()
    return (if (mode == ContentMode.MANGA) b.manga else b.novel).isNotEmpty()
}

fun hasSourcesFor(mode: ContentMode): Boolean {
    return try {
        val b = filterBucketsForMode(categorizedSources(), mode)
        b.anime.isNotEmpty() ||
            b.movies.isNotEmpty() ||
            b.nsfw.isNotEmpty() ||
            b.manga.isNotEmpty() ||
            b.novel.isNotEmpty()
    } catch (e: Throwable) {
        Log.d(TAG, "hasSourcesFor($mode) -> true fallback: ${e.message}")
        true
    }
}

private val CS_TAG_COLOR = Color(0xFF7EA2FF)
private val ANI_TAG_COLOR = Color(0xFFBB8CFF)
private val MIHON_TAG_COLOR = Color(0xFF6FD8A8)
private val LNR_TAG_COLOR = Color(0xFFF6A96B)
private val MG_TAG_COLOR = Color(0xFF8B9CF6)

private data class TagAndName(val tag: String, val tagColor: Color, val name: String)

private fun resolveTagAndName(currentId: String): TagAndName = when {
    currentId.startsWith("cs:") -> {
        val name = sl.getOrNull<CloudStreamManager>()?.get(currentId)?.displayName
        TagAndName("CS", CS_TAG_COLOR, if (!name.isNullOrEmpty()) name else currentId)
    }
    currentId.startsWith("ani:") -> {
        val name = sl.getOrNull<AniyomiManager>()?.get(currentId)?.displayName
        TagAndName("ANI", ANI_TAG_COLOR, if (!name.isNullOrEmpty()) name else currentId)
    }
    currentId.startsWith("mihon:") -> {
        val name = sl.getOrNull<MihonManager>()?.get(currentId)?.displayName
        TagAndName("MIHON", MIHON_TAG_COLOR, if (!name.isNullOrEmpty()) name else currentId)
    }
    currentId.startsWith("lnr:") -> {
        val name = sl.getOrNull<LnReaderManager>()?.metaFor(currentId.substring(4))?.name
        TagAndName("LN", LNR_TAG_COLOR, if (!name.isNullOrEmpty()) name else currentId)
    }
    currentId.startsWith("mg:") -> {
        val name = sl.getOrNull<MangayomiManager>()?.get(currentId)?.displayName
        TagAndName("MG", MG_TAG_COLOR, if (!name.isNullOrEmpty()) name else currentId)
    }
    else -> {
        val entry = sl.getOrNull<ProviderRegistry>()?.entryFor(currentId)
        val name = if (entry != null && entry.displayName.isNotEmpty()) {
            entry.displayName
        } else {
            entry?.name ?: currentId
        }
        TagAndName("ZAN", AppColors.accent, name)
    }
}

/**
 * Compact pill button showing the active source that opens a tabbed source
 * picker bottom sheet when tapped.
 */
@Composable
fun SourceSwitcher(
    currentId: String,
    onChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
    onInstallSources: (() -> Unit)? = null,
    trailingBuilder: (@Composable (String) -> Unit)? = null,
) {
    val (tag, tagColor, name) = remember(currentId) { resolveTagAndName(currentId) }
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    var showPickerSheet by remember { mutableStateOf(false) }

    val chipContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .widthIn(max = 150.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), RoundedCornerShape(14.dp))
                .padding(start = 11.dp, end = 7.dp, top = 4.dp, bottom = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tag,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp,
                    color = tagColor,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.body.copy(
                        fontSize = 12.5.sp,
                        color = AppColors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(3.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = AppColors.textSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }

    if (isTv) {
        TvFocusable(
            onTap = { showPickerSheet = true },
            waitForKeyUp = true,
            variant = TvFocusVariant.FLOAT,
            scale = 1.02f,
            borderRadius = 14.dp,
            semanticLabel = name,
            testTag = "source_switcher_chip",
            modifier = modifier,
        ) {
            chipContent()
        }
    } else {
        Box(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(14.dp))
                .clickable { showPickerSheet = true }
                .testTag("source_switcher_chip"),
            contentAlignment = Alignment.Center,
        ) {
            chipContent()
        }
    }

    if (showPickerSheet) {
        SourcePickerBottomSheet(
            currentId = currentId,
            onDismiss = { showPickerSheet = false },
            onChoose = { picked ->
                showPickerSheet = false
                onChanged(picked)
            },
            onInstallSources = onInstallSources,
            trailingBuilder = trailingBuilder,
        )
    }
}

private fun sourcePickerMatches(query: String, label: String, repo: String?): Boolean {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return true
    if (label.lowercase(Locale.ROOT).contains(q)) return true
    return repo != null && repo.lowercase(Locale.ROOT).contains(q)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePickerBottomSheet(
    currentId: String,
    onDismiss: () -> Unit,
    onChoose: (String) -> Unit,
    onInstallSources: (() -> Unit)? = null,
    trailingBuilder: (@Composable (String) -> Unit)? = null,
    onAutoResolve: (() -> Unit)? = null,
    autoSelected: Boolean = false,
    extraMovieRows: List<SourcePickerRow> = emptyList(),
) {
    val mode = sl.getOrNull<ContentModeCubit>()?.state ?: ContentMode.ANIME
    val buckets = remember(mode, extraMovieRows) {
        val b = filterBucketsForMode(categorizedSources(), mode)
        if (!mode.isReading && extraMovieRows.isNotEmpty()) {
            b.copy(movies = b.movies + extraMovieRows)
        } else {
            b
        }
    }
    val relevant = if (mode.isReading) {
        listOf(if (mode == ContentMode.MANGA) buckets.manga else buckets.novel)
    } else {
        listOf(buckets.anime, buckets.movies, buckets.nsfw)
    }
    val total = relevant.sumOf { it.size }
    val showSearch = total > 6
    val screenH = LocalConfiguration.current.screenHeightDp
    val headers = relevant.count { it.isNotEmpty() }
    val searchH = if (showSearch) 56 else 0
    val autoRowH = if (onAutoResolve != null) 64 else 0
    val targetH = (24 + 48 + searchH + autoRowH + (total + headers) * 52 + 24)
        .toFloat()
        .coerceIn(260f, screenH * 0.85f)
        .dp

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.textTertiary.copy(alpha = 0.5f)),
            )
        },
    ) {
        SourcePickerSheetContent(
            buckets = buckets,
            currentId = currentId,
            targetHeight = targetH,
            showSearch = showSearch,
            mode = mode,
            onDismiss = onDismiss,
            onChoose = onChoose,
            onInstallSources = onInstallSources,
            trailingBuilder = trailingBuilder,
            onAutoResolve = onAutoResolve,
            autoSelected = autoSelected,
        )
    }
}

@Composable
private fun SourcePickerSheetContent(
    buckets: SourceBuckets,
    currentId: String,
    targetHeight: androidx.compose.ui.unit.Dp,
    showSearch: Boolean,
    mode: ContentMode,
    onDismiss: () -> Unit,
    onChoose: (String) -> Unit,
    onInstallSources: (() -> Unit)?,
    trailingBuilder: (@Composable (String) -> Unit)?,
    onAutoResolve: (() -> Unit)?,
    autoSelected: Boolean,
) {
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) }
    val pinnedIds by PinnedSources.notifier.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv

    val videoRows = remember(buckets) {
        (buckets.anime + buckets.movies).sortedBy { it.label.lowercase(Locale.ROOT) }
    }
    val hasAnySources = remember(buckets, mode) {
        if (mode.isReading) {
            (if (mode == ContentMode.MANGA) buckets.manga else buckets.novel).isNotEmpty()
        } else {
            buckets.anime.isNotEmpty() || buckets.movies.isNotEmpty() || buckets.nsfw.isNotEmpty()
        }
    }

    val tabs: List<Pair<String, Int>> = if (mode.isReading) {
        listOf((if (mode == ContentMode.MANGA) "Manga" else "Novel") to 0)
    } else {
        val eco = ecosystemTabs(videoRows)
        buildList {
            add("All" to 0)
            eco.forEachIndexed { idx, e -> add(e.title to (idx + 1)) }
            if (buckets.nsfw.isNotEmpty()) add("NSFW" to 100)
        }
    }
    if (selectedTab >= tabs.size) selectedTab = 0

    fun filterRows(rows: List<SourcePickerRow>): List<SourcePickerRow> =
        rows.filter { sourcePickerMatches(query, it.label, it.repo) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(targetHeight),
    ) {
        if (showSearch) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Search sources",
                        style = AppText.body.copy(color = AppColors.textSecondary),
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AppColors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = if (query.isEmpty()) {
                    null
                } else {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = AppColors.textSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                textStyle = AppText.body,
                shape = RoundedCornerShape(999.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = AppColors.surface2,
                    unfocusedContainerColor = AppColors.surface2,
                    focusedBorderColor = AppColors.accent,
                    unfocusedBorderColor = Color.Transparent,
                    cursorColor = AppColors.accent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .testTag("source_picker_search"),
            )
        }

        if (tabs.size > 1) {
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = AppColors.surface,
                contentColor = AppColors.accent,
                edgePadding = 16.dp,
                indicator = {
                    TabRowDefaults.PrimaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(selectedTab),
                        color = AppColors.accent,
                    )
                },
                divider = { HorizontalDivider(color = AppColors.hairline) },
            ) {
                tabs.forEachIndexed { index, (title, _) ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        selectedContentColor = AppColors.accent,
                        unselectedContentColor = AppColors.textSecondary,
                        text = {
                            Text(
                                text = title,
                                style = AppText.body.copy(fontWeight = FontWeight.SemiBold),
                            )
                        },
                    )
                }
            }
        } else {
            HorizontalDivider(color = AppColors.hairline)
        }

        if (onAutoResolve != null) {
            AutoResolveRow(
                active = autoSelected,
                isTv = isTv,
                onTap = {
                    onDismiss()
                    onAutoResolve()
                },
            )
            HorizontalDivider(color = AppColors.hairline)
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val activeCode = tabs.getOrNull(selectedTab)?.second ?: 0
            if (mode.isReading) {
                val bucket = if (mode == ContentMode.MANGA) buckets.manga else buckets.novel
                val filtered = filterRows(bucket)
                if (filtered.isEmpty()) {
                    if (bucket.isEmpty() && query.trim().isEmpty()) {
                        InstallSourcesEmptyState(
                            mode = mode,
                            isTv = isTv,
                            onInstall = onInstallSources?.let { fn ->
                                {
                                    onDismiss()
                                    fn()
                                }
                            },
                        )
                    } else {
                        EmptyState(
                            icon = Icons.Outlined.Source,
                            message = if (query.trim().isEmpty()) "No sources here" else "No matches",
                        )
                    }
                } else {
                    val sorted = filtered.filter { it.id in pinnedIds } +
                        filtered.filter { it.id !in pinnedIds }
                    SourceFlatList(
                        rows = sorted,
                        currentId = currentId,
                        autoSelected = autoSelected,
                        hasAutoResolve = onAutoResolve != null,
                        pinnedIds = pinnedIds,
                        isTv = isTv,
                        trailingBuilder = trailingBuilder,
                        onChoose = onChoose,
                        onLongPress = { id ->
                            coroutineScope.launch { PinnedSources.toggle(id) }
                        },
                    )
                }
            } else if (activeCode == 0) {
                val categories = listOf(
                    "Sources" to videoRows.filter { !isNuvioId(it.id) },
                    "Nuvio Plugins" to buckets.movies.filter { isNuvioId(it.id) },
                    "NSFW" to buckets.nsfw,
                ).filter { it.second.isNotEmpty() }
                val allRows = categories.flatMap { it.second }
                val pinned = filterRows(pinnedIds.flatMap { id -> allRows.filter { it.id == id } })
                val sections = buildList {
                    if (pinned.isNotEmpty()) add("Pinned" to pinned)
                    for ((title, rows) in categories) {
                        val unpinned = filterRows(rows.filter { it.id !in pinnedIds })
                        if (unpinned.isNotEmpty()) add(title to unpinned)
                    }
                }
                if (sections.isEmpty()) {
                    EmptyState(
                        icon = Icons.Outlined.Source,
                        message = if (query.trim().isEmpty()) "No enabled sources" else "No matches",
                    )
                } else {
                    val focusCandidates = sections.flatMap { it.second }
                    val autofocusId = autofocusSourceId(focusCandidates, currentId, isTv, autoSelected, onAutoResolve != null)
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        for ((headerTitle, rows) in sections) {
                            item(key = "hdr_$headerTitle") {
                                Text(
                                    text = headerTitle.uppercase(Locale.ROOT),
                                    style = AppText.overline.copy(color = AppColors.textTertiary),
                                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
                                )
                            }
                            itemsIndexed(rows, key = { idx, s -> "${headerTitle}_${s.id}_$idx" }) { _, s ->
                                SourceRowItem(
                                    row = s,
                                    isActive = !autoSelected && s.id == currentId,
                                    isPinned = s.id in pinnedIds,
                                    autofocus = autofocusId == s.id,
                                    isTv = isTv,
                                    trailing = trailingBuilder?.let { { it(s.id) } },
                                    onTap = { onChoose(s.id) },
                                    onLongPress = {
                                        coroutineScope.launch { PinnedSources.toggle(s.id) }
                                    },
                                )
                            }
                        }
                    }
                }
            } else {
                val eco = ecosystemTabs(videoRows)
                val tabRows = if (activeCode == 100) {
                    buckets.nsfw
                } else {
                    eco.getOrNull(activeCode - 1)?.rows ?: emptyList()
                }
                val filtered = filterRows(tabRows)
                if (filtered.isEmpty()) {
                    EmptyState(
                        icon = Icons.Outlined.Source,
                        message = if (query.trim().isEmpty()) "No sources here" else "No matches",
                    )
                } else {
                    val sorted = filtered.filter { it.id in pinnedIds } +
                        filtered.filter { it.id !in pinnedIds }
                    SourceFlatList(
                        rows = sorted,
                        currentId = currentId,
                        autoSelected = autoSelected,
                        hasAutoResolve = onAutoResolve != null,
                        pinnedIds = pinnedIds,
                        isTv = isTv,
                        trailingBuilder = trailingBuilder,
                        onChoose = onChoose,
                        onLongPress = { id ->
                            coroutineScope.launch { PinnedSources.toggle(id) }
                        },
                    )
                }
            }
        }

        if (pinnedIds.isEmpty() && hasAnySources) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.PushPin,
                    contentDescription = null,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Long-press a source to pin it to the top",
                    style = AppText.caption,
                )
            }
        }
    }
}

private fun autofocusSourceId(
    rows: List<SourcePickerRow>,
    currentId: String,
    isTv: Boolean,
    autoSelected: Boolean,
    hasAutoResolve: Boolean,
): String? {
    if (!isTv || rows.isEmpty()) return null
    if (autoSelected && hasAutoResolve) return null
    if (rows.any { it.id == currentId }) return currentId
    return rows.first().id
}

@Composable
private fun SourceFlatList(
    rows: List<SourcePickerRow>,
    currentId: String,
    autoSelected: Boolean,
    hasAutoResolve: Boolean,
    pinnedIds: List<String>,
    isTv: Boolean,
    trailingBuilder: (@Composable (String) -> Unit)?,
    onChoose: (String) -> Unit,
    onLongPress: (String) -> Unit,
) {
    val autofocusId = autofocusSourceId(rows, currentId, isTv, autoSelected, hasAutoResolve)
    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        itemsIndexed(rows, key = { idx, s -> "${s.id}_$idx" }) { _, s ->
            SourceRowItem(
                row = s,
                isActive = !autoSelected && s.id == currentId,
                isPinned = s.id in pinnedIds,
                autofocus = autofocusId == s.id,
                isTv = isTv,
                trailing = trailingBuilder?.let { { it(s.id) } },
                onTap = { onChoose(s.id) },
                onLongPress = { onLongPress(s.id) },
            )
        }
    }
}

@Composable
private fun AutoResolveRow(
    active: Boolean,
    isTv: Boolean,
    onTap: () -> Unit,
) {
    val accent = AppColors.accent
    val rowBody: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (active) accent.copy(alpha = 0.10f) else Color.Transparent)
                .drawBehind {
                    if (active) {
                        drawRect(color = accent, topLeft = Offset.Zero, size = Size(3.dp.toPx(), size.height))
                    }
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = if (active) accent else AppColors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto Resolve",
                    style = AppText.headline.copy(
                        color = if (active) accent else AppColors.textPrimary,
                    ),
                )
                Text(
                    text = "Picks the best working source automatically",
                    style = AppText.caption,
                )
            }
        }
    }
    if (isTv) {
        TvListFocusable(
            autofocus = active,
            onTap = onTap,
            semanticLabel = "Auto Resolve",
            testTag = "source_picker_auto_resolve",
        ) {
            rowBody()
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable(onClick = onTap)
                .testTag("source_picker_auto_resolve"),
        ) {
            rowBody()
        }
    }
}

@Composable
private fun InstallSourcesEmptyState(
    mode: ContentMode,
    isTv: Boolean,
    onInstall: (() -> Unit)?,
) {
    if (isTv && onInstall != null) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Outlined.Source,
                    contentDescription = null,
                    tint = AppColors.textTertiary,
                    modifier = Modifier.size(48.dp),
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "No ${mode.label} sources yet",
                    textAlign = TextAlign.Center,
                    style = AppText.body,
                )
                Spacer(modifier = Modifier.height(16.dp))
                TvFocusable(
                    autofocus = true,
                    variant = TvFocusVariant.PILL,
                    onTap = onInstall,
                    semanticLabel = "Browse repositories",
                ) { focused ->
                    Surface(
                        color = if (focused) Color.White else AppColors.accent,
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        Text(
                            text = "Browse repositories",
                            style = AppText.button.copy(color = if (focused) Color.Black else Color.White),
                            modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    } else {
        EmptyState(
            icon = Icons.Outlined.Source,
            message = "No ${mode.label} sources yet",
            actionLabel = if (onInstall != null) "Browse repositories" else null,
            onAction = onInstall,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourceRowItem(
    row: SourcePickerRow,
    isActive: Boolean,
    isPinned: Boolean,
    autofocus: Boolean,
    isTv: Boolean,
    trailing: (@Composable () -> Unit)?,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val accent = AppColors.accent
    val rowContent: @Composable (Boolean) -> Unit = { showTrailing ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(if (isActive) accent.copy(alpha = 0.10f) else Color.Transparent)
                .drawBehind {
                    if (isActive) {
                        drawRect(color = accent, topLeft = Offset.Zero, size = Size(3.dp.toPx(), size.height))
                    }
                }
                .padding(start = 14.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceIconTile(
                name = sourceRowName(row.label),
                icon = row.icon,
                modifier = Modifier.padding(end = 10.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = row.label, style = AppText.headline)
                if (!row.repo.isNullOrEmpty()) {
                    Text(
                        text = row.repo,
                        style = AppText.body.copy(
                            fontSize = 11.5.sp,
                            lineHeight = 13.sp,
                            color = AppColors.textTertiary,
                        ),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (isPinned) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = "Pinned",
                    tint = AppColors.textTertiary,
                    modifier = Modifier
                        .padding(end = if (isActive || (showTrailing && trailing != null)) 10.dp else 0.dp)
                        .size(15.dp),
                )
            }
            if (showTrailing && trailing != null) {
                trailing()
            }
        }
    }

    if (isTv) {
        if (trailing != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvListFocusable(
                    autofocus = autofocus,
                    onTap = onTap,
                    onLongPress = onLongPress,
                    semanticLabel = row.label,
                    modifier = Modifier.weight(1f),
                ) {
                    rowContent(false)
                }
                trailing()
            }
        } else {
            TvListFocusable(
                autofocus = autofocus,
                onTap = onTap,
                onLongPress = onLongPress,
                semanticLabel = row.label,
            ) {
                rowContent(false)
            }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .combinedClickable(
                    onClick = onTap,
                    onLongClick = onLongPress,
                )
                .testTag("source_row_${row.id}"),
        ) {
            rowContent(true)
        }
    }
}
