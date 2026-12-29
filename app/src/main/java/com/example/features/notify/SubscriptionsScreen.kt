/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Migrated 1:1 from: lib/features/notify/subscriptions_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 * Ported with Claude.ai help (2026-12-28), reviewed against core APIs.
 * Note: comment-notifications section not yet ported (needs comments feature).
 */
package com.example.features.notify

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.announce.Announcement
import com.example.core.announce.AnnouncementStore
import com.example.core.models.MediaItem
import com.example.core.models.ProviderType
import com.example.core.notify.CsNotify
import com.example.core.notify.Subscription
import com.example.core.notify.SubscriptionChecker
import com.example.core.notify.SubscriptionStore
import com.example.core.notify.openShowFromNotification
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.features.announce.AnnouncementSheet
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val WarningTint = Color(0xFFF2B01E)

internal fun Subscription.sourceLabel(): String =
    sourceName ?: if (sourceId.startsWith("cs:")) sourceId.substring(3) else sourceId

internal fun Subscription.toDetailItem() = MediaItem(
    id = url,
    title = title,
    url = url,
    type = ProviderType.ANIME,
    sourceId = sourceId,
    cover = cover,
    coverHeaders = coverHeaders,
)

@Composable
private fun imageRequest(url: String, headers: Map<String, String>?): ImageRequest {
    val context = LocalContext.current
    return remember(url, headers) {
        ImageRequest.Builder(context)
            .data(url)
            .apply { headers?.forEach { (k, v) -> addHeader(k, v) } }
            .build()
    }
}

@Composable
internal fun SubscriptionCover(s: Subscription) {
    val modifier = Modifier.size(44.dp, 62.dp).clip(RoundedCornerShape(6.dp))
    val placeholder = MaterialTheme.colorScheme.surfaceVariant
    val cover = s.cover
    if (cover.isNullOrEmpty()) {
        Box(modifier.background(placeholder))
    } else {
        AsyncImage(
            model = imageRequest(cover, s.coverHeaders),
            contentDescription = null,
            modifier = modifier,
            error = ColorPainter(placeholder),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
internal fun NotifyEmptyState(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.NotificationsNone,
            contentDescription = null,
            tint = AppColors.textTertiary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            message,
            style = AppText.body.copy(color = AppColors.textSecondary),
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    subscriptionStore: SubscriptionStore,
    announcementStore: AnnouncementStore,
    subscriptionChecker: SubscriptionChecker,
    isTv: Boolean,
    isSourceInstalled: (String) -> Boolean,
    onOpenDetail: (MediaItem) -> Unit,
    onOpenSources: () -> Unit,
    onBack: () -> Unit,
) {
    // Viewing the list clears the "new announcement" badge (TV too).
    LaunchedEffect(announcementStore) { announcementStore.markAllSeen() }

    if (isTv) {
        SubscriptionsScreenTv(subscriptionStore, isSourceInstalled, onOpenDetail, onBack)
        return
    }

    var subs by remember { mutableStateOf(subscriptionStore.all()) }
    var announcements by remember { mutableStateOf(announcementStore.all()) }
    var restoreGeneration by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var openAnnouncement by remember { mutableStateOf<Announcement?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(subscriptionStore) {
        subs = subscriptionStore.all()
        subscriptionStore.changes.collect { subs = subscriptionStore.all() }
    }
    LaunchedEffect(announcementStore) {
        announcements = announcementStore.all()
        announcementStore.changes.collect { announcements = announcementStore.all() }
    }

    val deletedText = stringResource(R.string.notification_deleted)
    val clearedText = stringResource(R.string.notifications_cleared)
    val undoText = stringResource(R.string.undo)
    val checkingText = stringResource(R.string.checking_for_new_episodes)

    fun showUndo(message: String, removed: List<Map<*, *>>) {
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            val result = snackbar.showSnackbar(
                message = message,
                actionLabel = undoText.takeIf { removed.isNotEmpty() },
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                removed.forEach { announcementStore.putBack(it) }
                restoreGeneration++
                announcements = announcementStore.all()
            }
        }
    }

    // Deletes for good (with Undo); the store keeps a tombstone.
    fun delete(a: Announcement) {
        val removed = announcementStore.remove(a.id)
        announcements = announcementStore.all()
        showUndo(deletedText, listOfNotNull(removed))
    }

    fun unsubscribe(s: Subscription) {
        subscriptionStore.remove(s.sourceId, s.url)
        subs = subscriptionStore.all()
        scope.launch {
            // Drop it from the native worker too, even if the screen closes.
            withContext(NonCancellable) {
                runCatching { CsNotify.sync(subscriptionStore.all()) }
            }
        }
    }

    fun checkNow() {
        scope.launch { snackbar.showSnackbar(checkingText) }
        scope.launch {
            withContext(NonCancellable) {
                runCatching { subscriptionChecker.checkAll() } // JS sources
                runCatching { CsNotify.checkNow() } // CS sources (native worker)
            }
            subs = subscriptionStore.all()
            announcements = announcementStore.all()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.notifications), style = AppText.barTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    if (announcements.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.clear_all))
                        }
                    }
                    if (subs.isNotEmpty()) {
                        IconButton(onClick = { checkNow() }) {
                            Icon(Icons.Rounded.Refresh, stringResource(R.string.check_now))
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (subs.isEmpty() && announcements.isEmpty()) {
            NotifyEmptyState(
                stringResource(R.string.no_notifications_yet),
                Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                if (announcements.isNotEmpty()) {
                    item(key = "h-announcements") {
                        SectionHeader(stringResource(R.string.announcements))
                    }
                    items(announcements, key = { "a-${it.id}-$restoreGeneration" }) { a ->
                        AnnouncementRow(
                            a = a,
                            onClick = {
                                if (a.isEpisodeAlert) {
                                    scope.launch {
                                        openShowFromNotification("${a.sourceId}|${a.showUrl}")
                                    }
                                } else {
                                    openAnnouncement = a
                                }
                            },
                            onDelete = { delete(a) },
                        )
                    }
                }
                if (subs.isNotEmpty()) {
                    item(key = "h-subs") {
                        if (announcements.isNotEmpty()) Spacer(Modifier.height(8.dp))
                        SectionHeader(stringResource(R.string.subscribed_shows))
                    }
                    items(subs, key = { "s-${it.key}" }) { s ->
                        val missing = !isSourceInstalled(s.sourceId)
                        SubscriptionRow(
                            s = s,
                            missing = missing,
                            // Without its source the show can't be opened.
                            modifier = Modifier.clickable {
                                if (missing) onOpenSources() else onOpenDetail(s.toDetailItem())
                            },
                            trailing = {
                                IconButton(onClick = { unsubscribe(s) }) {
                                    Icon(
                                        Icons.Outlined.NotificationsOff,
                                        stringResource(R.string.turn_off),
                                        tint = AppColors.textSecondary,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_all_notifications_question)) },
            text = { Text(stringResource(R.string.clear_all_notifications_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    val removed = announcementStore.clearAll()
                    announcements = announcementStore.all()
                    showUndo(clearedText, removed)
                }) {
                    Text(stringResource(R.string.clear_all), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    openAnnouncement?.let { a ->
        AnnouncementSheet(a = a, isTv = false, onDismiss = { openAnnouncement = null })
    }
}

@Composable
private fun SectionHeader(label: String) {
    Text(
        label.uppercase(),
        style = AppText.caption.copy(
            color = AppColors.textSecondary,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
        ),
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 6.dp),
    )
}

@Composable
internal fun SubscriptionRow(
    s: Subscription,
    missing: Boolean,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { SubscriptionCover(s) },
        headlineContent = {
            Text(
                s.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = AppText.body.copy(color = AppColors.textPrimary),
            )
        },
        supportingContent = {
            Column {
                Text(s.sourceLabel(), style = AppText.caption)
                if (missing) {
                    val name = s.sourceName
                    Text(
                        if (name != null) {
                            stringResource(R.string.install_source_for_alerts, name)
                        } else {
                            stringResource(R.string.install_show_source_for_alerts)
                        },
                        style = AppText.caption.copy(color = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        },
        trailingContent = trailing,
    )
}

@Composable
private fun TintedAvatar(icon: ImageVector, tint: Color) {
    Box(
        Modifier.size(40.dp).background(tint.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnnouncementRow(a: Announcement, onClick: () -> Unit, onDelete: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val (icon, tint) = when (a.type) {
        "warning" -> Icons.Rounded.WarningAmber to WarningTint
        "update" -> Icons.Rounded.SystemUpdate to accent
        "episode" -> Icons.Rounded.PlayCircleOutline to accent
        else -> Icons.Rounded.Campaign to accent
    }
    val dismissState = rememberSwipeToDismissBoxState()
    val currentOnDelete by rememberUpdatedState(onDelete)
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) currentOnDelete()
    }

    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            val fromStart =
                dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Red.copy(alpha = 0.85f))
                    .padding(horizontal = 20.dp),
                contentAlignment = if (fromStart) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = Color.White)
            }
        },
    ) {
        ListItem(
            // Opaque, so the delete background only shows while swiping.
            colors = ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
            modifier = Modifier.clickable(onClick = onClick),
            leadingContent = {
                val url = a.imageUrl
                if (url.isNullOrEmpty()) {
                    TintedAvatar(icon, tint)
                } else {
                    // A show's cover is a portrait poster; a news image is square.
                    SubcomposeAsyncImage(
                        model = imageRequest(url, a.imageHeaders),
                        contentDescription = null,
                        modifier = Modifier
                            .size(44.dp, if (a.isEpisodeAlert) 62.dp else 44.dp)
                            .clip(RoundedCornerShape(if (a.isEpisodeAlert) 6.dp else 8.dp)),
                        error = { TintedAvatar(icon, tint) },
                        contentScale = ContentScale.Crop,
                    )
                }
            },
            headlineContent = {
                Text(
                    a.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.body.copy(
                        color = AppColors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            },
            supportingContent = if (a.body.isEmpty()) null else {
                {
                    Text(
                        a.body,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = AppText.caption,
                    )
                }
            },
            trailingContent = {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Rounded.Close,
                        stringResource(R.string.delete),
                        tint = AppColors.textSecondary,
                    )
                }
            },
        )
    }
}
