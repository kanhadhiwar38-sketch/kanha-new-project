/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/tracker_sync_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.anilist.AniListService
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.models.WatchStatus
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.MediaKind
import com.example.core.tracker.Tracker
import com.example.core.tracker.TrackerBindingStore
import com.example.core.tracker.TrackerEntry
import com.example.core.tracker.TrackerHub
import com.example.core.tracker.TrackerSearchResult
import com.example.core.tracker.airsIn
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.tv.TvListFocusable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Sync bottom sheet for editing status / progress / score / privacy / match
 * either across all connected trackers ([tracker] == null) or for a single tracker.
 *
 * Passes the new episode/chapter progress back to [onDismiss] if changed, or null.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackerSyncSheet(
    title: String,
    isAnime: Boolean,
    reading: Boolean = false,
    malId: Int? = null,
    tmdbId: Int? = null,
    tmdbIsTv: Boolean = false,
    imdbId: String? = null,
    bindingKey: String? = null,
    tracker: Tracker? = null,
    onDismiss: (appliedProgress: Int?) -> Unit,
) {
    val hub = remember { sl.get<TrackerHub>() }
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    val kind = when {
        reading -> MediaKind.MANGA
        isAnime -> MediaKind.ANIME
        tmdbIsTv -> MediaKind.TV
        else -> MediaKind.MOVIE
    }
    val supportsPrivacy = remember(tracker, hub) {
        if (tracker != null) {
            tracker is AniListService
        } else {
            hub.connected.any { it is AniListService }
        }
    }

    var pinnedIds by remember(bindingKey) {
        mutableStateOf(
            if (bindingKey != null) sl.get<TrackerBindingStore>().get(bindingKey) else emptyMap(),
        )
    }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }

    var matchedTitle by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<WatchStatus?>(null) }
    var score by remember { mutableIntStateOf(0) }
    var progress by remember { mutableIntStateOf(0) }
    var maxEpisodes by remember { mutableStateOf<Int?>(null) }
    var nextEp by remember { mutableStateOf<Int?>(null) }
    var nextAtMs by remember { mutableStateOf<Long?>(null) }
    var isPrivate by remember { mutableStateOf(false) }

    var initStatus by remember { mutableStateOf<WatchStatus?>(null) }
    var initScore by remember { mutableIntStateOf(0) }
    var initProgress by remember { mutableIntStateOf(0) }
    var initPrivate by remember { mutableStateOf(false) }
    var conflicts by remember { mutableStateOf<List<TrackerEntry>>(emptyList()) }

    var showMatchPicker by remember { mutableStateOf(false) }
    var showCustomLists by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(reloadNonce, tracker, pinnedIds) {
        loading = true
        val entry: TrackerEntry?
        var loadedConflicts: List<TrackerEntry> = emptyList()
        var loadedPrivate = isPrivate

        if (tracker != null) {
            entry = try {
                tracker.fetchEntry(
                    malId = malId,
                    title = if (isAnime || reading) title else null,
                    tmdbId = tmdbId,
                    tmdbIsTv = tmdbIsTv,
                    imdbId = imdbId,
                    pinnedId = pinnedIds[tracker.displayName],
                    kind = kind,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (tracker is AniListService) {
                loadedPrivate = entry?.isPrivate ?: false
            }
        } else {
            val all = hub.fetchEntries(
                malId = malId,
                title = if (isAnime || reading) title else null,
                tmdbId = tmdbId,
                tmdbIsTv = tmdbIsTv,
                imdbId = imdbId,
                pinnedIds = pinnedIds,
                kind = kind,
            )
            loadedPrivate = all.firstOrNull { it.trackerName == "AniList" }?.isPrivate ?: false
            val withProgress = all.filter { it.onList && (it.progress ?: 0) > 0 }
            if (withProgress.mapNotNull { it.progress }.toSet().size >= 2) {
                loadedConflicts = withProgress
            }
            entry = all.firstOrNull { it.onList } ?: all.firstOrNull()
        }

        conflicts = loadedConflicts
        matchedTitle = entry?.title
        isPrivate = loadedPrivate
        initPrivate = loadedPrivate
        status = entry?.status
        score = (entry?.score ?: 0.0).roundToInt().coerceIn(0, 10)
        progress = if (loadedConflicts.isEmpty()) {
            entry?.progress ?: 0
        } else {
            loadedConflicts.maxOf { it.progress ?: 0 }
        }
        maxEpisodes = if (reading) entry?.chapters else entry?.maxEpisodes
        nextEp = entry?.nextAiringEpisode
        nextAtMs = entry?.nextAiringAtMs
        initStatus = status
        initScore = score
        initProgress = entry?.progress ?: 0
        loading = false
    }

    fun apply() {
        if (saving) return
        val statusChanged = status != initStatus
        val scoreChanged = score != initScore
        val progressChanged = progress != initProgress
        val privacyChanged = supportsPrivacy && isPrivate != initPrivate
        if (!statusChanged && !scoreChanged && !progressChanged && !privacyChanged) {
            onDismiss(null)
            return
        }
        saving = true
        scope.launch {
            try {
                if (tracker != null) {
                    tracker.updateEntry(
                        malId = malId,
                        title = if (isAnime || reading) title else null,
                        tmdbId = tmdbId,
                        tmdbIsTv = tmdbIsTv,
                        imdbId = imdbId,
                        pinnedId = pinnedIds[tracker.displayName],
                        status = if (statusChanged) status else null,
                        score = if (scoreChanged) score.toDouble() else null,
                        progress = if (progressChanged) progress else null,
                        isPrivate = if (privacyChanged) isPrivate else null,
                        kind = kind,
                    )
                } else {
                    hub.updateEntry(
                        malId = malId,
                        title = if (isAnime || reading) title else null,
                        tmdbId = tmdbId,
                        tmdbIsTv = tmdbIsTv,
                        imdbId = imdbId,
                        pinnedIds = pinnedIds,
                        status = if (statusChanged) status else null,
                        score = if (scoreChanged) score.toDouble() else null,
                        progress = if (progressChanged) progress else null,
                        isPrivate = if (privacyChanged) isPrivate else null,
                        kind = kind,
                    )
                }
                val names = tracker?.displayName ?: hub.connected.joinToString(", ") { it.displayName }
                GlobalMessenger.showGlobalSnack("Synced to $names")
                onDismiss(if (progressChanged) progress else null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                saving = false
                GlobalMessenger.showGlobalSnack("Could not save changes. Please try again.")
            }
        }
    }

    if (showMatchPicker) {
        TrackerMatchPickerSheet(
            initialQuery = title,
            tracker = tracker,
            kind = kind,
            onPick = { picked ->
                showMatchPicker = false
                pinnedIds = pinnedIds + (picked.trackerName to picked.id)
                if (bindingKey != null) {
                    sl.get<TrackerBindingStore>().set(bindingKey, picked.trackerName, picked.id)
                }
                reloadNonce++
            },
            onDismiss = { showMatchPicker = false },
        )
    }

    if (showCustomLists && tracker is AniListService) {
        AniListCustomListsSheet(
            service = tracker,
            item = MediaItem(
                id = title,
                title = title,
                url = "",
                type = if (reading) ProviderType.MANGA else ProviderType.ANIME,
                sourceId = "",
                malId = malId,
            ),
            current = emptyList(),
            onDismiss = { showCustomLists = false },
        )
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss(null) },
        sheetState = sheetState,
        containerColor = AppColors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.hairline),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "Tracking", style = AppText.headline)
            Spacer(modifier = Modifier.height(2.dp))

            if (tracker != null) {
                Text(text = tracker.displayName, style = AppText.caption)
            } else {
                val names = remember(hub) { hub.connected.map { it.displayName } }
                if (!reading) {
                    Text(text = names.joinToString("  ·  "), style = AppText.caption)
                } else {
                    Text(
                        text = buildAnnotatedString {
                            names.forEachIndexed { i, n ->
                                if (i > 0) append("  ·  ")
                                if (n == "Simkl") {
                                    withStyle(SpanStyle(color = AppColors.textTertiary)) {
                                        append("$n (no manga)")
                                    }
                                } else {
                                    append(n)
                                }
                            }
                        },
                        style = AppText.caption,
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            if (loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.4.dp,
                        modifier = Modifier.size(26.dp),
                    )
                }
            } else {
                if (conflicts.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.accent.copy(alpha = 0.10f))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = "Your trackers disagree",
                            style = AppText.body.copy(
                                color = AppColors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val unit = if (reading) "ch" else "ep"
                        for (e in conflicts) {
                            Text(
                                text = "${e.trackerName}  ·  $unit ${e.progress}",
                                style = AppText.caption,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Applying sets them all to the number below.",
                            style = AppText.caption,
                        )
                    }
                }

                Text(text = "STATUS", style = AppText.overline)
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WatchStatus.entries.forEachIndexed { idx, s ->
                        val selected = status == s
                        val chipBg by animateColorAsState(
                            targetValue = if (selected) AppColors.accent else AppColors.surface2,
                            animationSpec = tween(durationMillis = 140),
                            label = "sync_status_bg",
                        )
                        val chipVisual: @Composable () -> Unit = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(chipBg)
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    text = s.shortLabel,
                                    style = AppText.body.copy(
                                        color = if (selected) Color.White else AppColors.textSecondary,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                )
                            }
                        }
                        SyncFocusableWrapper(
                            isTv = isTv,
                            autofocus = idx == 0,
                            semanticLabel = "${s.shortLabel} status",
                            testTag = "tracker_sync_status_${s.key}",
                            onTap = { status = if (selected) null else s },
                        ) {
                            chipVisual()
                        }
                    }
                }

                if (supportsPrivacy) {
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable(enabled = !saving) { isPrivate = !isPrivate }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Private on AniList",
                                style = AppText.body.copy(color = AppColors.textPrimary),
                            )
                            Text(
                                text = "Hidden from your public profile and followers",
                                style = AppText.caption,
                            )
                        }
                        Switch(
                            checked = isPrivate,
                            onCheckedChange = if (saving) null else { v -> isPrivate = v },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AppColors.accent,
                            ),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                Text(text = "SCORE", style = AppText.overline)
                Spacer(modifier = Modifier.height(10.dp))
                SyncStepperRow(
                    value = if (score == 0) "Unrated" else "$score / 10",
                    isTv = isTv,
                    onMinus = { score = (score - 1).coerceAtLeast(0) },
                    onPlus = { score = (score + 1).coerceAtMost(10) },
                    testTagPrefix = "tracker_sync_score",
                )

                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (reading) "CHAPTERS READ" else "EPISODES WATCHED",
                        style = AppText.overline,
                    )
                    val ep = nextEp
                    val airingAt = nextAtMs
                    if (ep != null && airingAt != null) {
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "Ep $ep airs in ${airsIn(airingAt)}",
                            style = AppText.caption.copy(color = AppColors.accent),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                SyncStepperRow(
                    value = if (maxEpisodes != null && maxEpisodes!! > 0) {
                        "$progress / $maxEpisodes"
                    } else {
                        progress.toString()
                    },
                    isTv = isTv,
                    onMinus = { progress = (progress - 1).coerceAtLeast(0) },
                    onPlus = {
                        val upper = maxEpisodes
                        progress = if (upper != null && upper > 0 && progress >= upper) {
                            upper
                        } else {
                            progress + 1
                        }
                    },
                    testTagPrefix = "tracker_sync_progress",
                )

                Spacer(modifier = Modifier.height(22.dp))
                SyncFocusableWrapper(
                    isTv = isTv,
                    variant = TvFocusVariant.BOX,
                    scale = 1.03f,
                    semanticLabel = "Apply tracking changes",
                    testTag = "tracker_sync_apply",
                    onTap = { if (!saving) apply() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppColors.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.4.dp,
                                modifier = Modifier.size(22.dp),
                            )
                        } else {
                            Text(
                                text = "Apply",
                                style = AppText.button.copy(color = Color.White),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                if (!matchedTitle.isNullOrEmpty()) {
                    Text(
                        text = "Matched: $matchedTitle",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = AppText.caption,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }

                SyncFocusableWrapper(
                    isTv = isTv,
                    variant = TvFocusVariant.ROW,
                    scale = 1.02f,
                    semanticLabel = "Change matched title",
                    testTag = "tracker_sync_change_match",
                    onTap = { showMatchPicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Wrong title?  Change match",
                            style = AppText.body.copy(color = AppColors.textSecondary),
                        )
                    }
                }

                if (tracker is AniListService) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("tracker_sync_custom_lists")
                            .clickable { showCustomLists = true }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "AniList custom lists",
                            style = AppText.body.copy(color = AppColors.textSecondary),
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Search-and-pick dialog/sheet to bind a show to the exact tracker entry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackerMatchPickerSheet(
    initialQuery: String,
    tracker: Tracker? = null,
    kind: MediaKind = MediaKind.ANIME,
    onPick: (TrackerSearchResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val hub = remember { sl.get<TrackerHub>() }
    val isTv = sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var searching by remember { mutableStateOf(true) }
    var results by remember { mutableStateOf<List<TrackerSearchResult>>(emptyList()) }
    var searchNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(searchNonce) {
        val q = query.trim()
        if (q.isEmpty()) {
            searching = false
            return@LaunchedEffect
        }
        searching = true
        results = if (tracker != null) {
            try {
                tracker.searchEntries(q, kind = kind)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            hub.searchEntries(q, kind = kind)
        }
        searching = false
    }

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
                .heightIn(max = 560.dp)
                .padding(bottom = 12.dp),
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AppColors.hairline),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search the correct title…", style = AppText.body) },
                    singleLine = true,
                    textStyle = AppText.body.copy(color = AppColors.textPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { searchNonce++ }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppColors.surface2,
                        unfocusedContainerColor = AppColors.surface2,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tracker_match_search_input"),
                )
                Spacer(modifier = Modifier.width(8.dp))
                SyncFocusableWrapper(
                    isTv = isTv,
                    variant = TvFocusVariant.BOX,
                    semanticLabel = "Search",
                    testTag = "tracker_match_search_button",
                    onTap = { searchNonce++ },
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = Color.White,
                        )
                    }
                }
            }

            when {
                searching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.4.dp,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "No matches found", style = AppText.body)
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .padding(horizontal = 12.dp),
                    ) {
                        itemsIndexed(
                            items = results,
                            key = { idx, r -> "${r.trackerName}_${r.id}_$idx" },
                        ) { idx, result ->
                            val subtitleParts = buildList {
                                add(result.trackerName)
                                val sub = result.subtitle
                                if (!sub.isNullOrEmpty()) add(sub)
                                val eps = result.maxEpisodes
                                if (eps != null) add("$eps eps")
                            }
                            val rowContent: @Composable () -> Unit = {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 42.dp, height = 60.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(AppColors.surface2),
                                    ) {
                                        val cover = result.cover
                                        if (!cover.isNullOrEmpty()) {
                                            SizedCachedImage(
                                                imageUrl = cover,
                                                contentDescription = result.title,
                                                width = 42.dp,
                                                height = 60.dp,
                                                contentScale = ContentScale.Crop,
                                                placeholder = { Box(Modifier.background(AppColors.surface2)) },
                                                error = { Box(Modifier.background(AppColors.surface2)) },
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = result.title,
                                            style = AppText.body.copy(color = AppColors.textPrimary),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = subtitleParts.joinToString("  ·  "),
                                            style = AppText.caption,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            if (isTv) {
                                TvFocusable(
                                    onTap = { onPick(result) },
                                    autofocus = idx == 0,
                                    variant = TvFocusVariant.BOX,
                                    scale = 1.03f,
                                    semanticLabel = "${result.title}, ${result.trackerName}",
                                    testTag = "tracker_match_result_$idx",
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    rowContent()
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .testTag("tracker_match_result_$idx")
                                        .clickable { onPick(result) },
                                ) {
                                    rowContent()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncStepperRow(
    value: String,
    isTv: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    testTagPrefix: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SyncRoundButton(
            icon = Icons.Rounded.Remove,
            semantic = "Decrease",
            isTv = isTv,
            testTag = "${testTagPrefix}_minus",
            onTap = onMinus,
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = value,
                style = AppText.headline.copy(fontWeight = FontWeight.SemiBold),
            )
        }
        SyncRoundButton(
            icon = Icons.Rounded.Add,
            semantic = "Increase",
            isTv = isTv,
            testTag = "${testTagPrefix}_plus",
            onTap = onPlus,
        )
    }
}

@Composable
private fun SyncRoundButton(
    icon: ImageVector,
    semantic: String,
    isTv: Boolean,
    testTag: String,
    onTap: () -> Unit,
) {
    SyncFocusableWrapper(
        isTv = isTv,
        semanticLabel = semantic,
        variant = TvFocusVariant.BOX,
        scale = 1.12f,
        testTag = testTag,
        onTap = onTap,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(AppColors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = semantic,
                tint = AppColors.textPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SyncFocusableWrapper(
    isTv: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    semanticLabel: String? = null,
    autofocus: Boolean = false,
    variant: TvFocusVariant = TvFocusVariant.BOX,
    scale: Float = 1.06f,
    testTag: String? = null,
    content: @Composable () -> Unit,
) {
    if (isTv) {
        TvFocusable(
            onTap = onTap,
            autofocus = autofocus,
            variant = variant,
            scale = scale,
            semanticLabel = semanticLabel,
            testTag = testTag,
            modifier = modifier,
        ) {
            content()
        }
    } else {
        Box(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(12.dp))
                .let { if (testTag != null) it.testTag(testTag) else it }
                .clickable(onClick = onTap),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
