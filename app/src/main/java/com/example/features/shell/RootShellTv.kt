/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/shell/root_shell_tv.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.shell

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.AppConfig
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.profiles.ViewerProfileStore
import com.example.core.theme.AppColors
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.tv.TvShellTab
import com.example.core.tv.TvShellTabScope
import com.example.core.ui.GlobalMessenger
import com.example.features.auth.AuthCubit
import com.example.features.auth.AuthState
import com.example.features.auth.LogoutProgressDialog
import com.example.features.auth.SafeLogoutConfirmDialog
import com.example.features.auth.backupAndLogout
import com.example.features.auth.hasLocalLibraryData
import com.example.features.onboarding.ZangetsuVectorMark
import kotlinx.coroutines.launch

private val NAV_EXPANDED_WIDTH = 224.dp
private val RAIL_H_PAD = 18.dp
private val ICON_SLOT_WIDTH = 38.dp
private val NAV_COLLAPSED_WIDTH = ICON_SLOT_WIDTH + RAIL_H_PAD * 2

private data class TvRailItem(
    val index: Int,
    val label: String,
    val icon: ImageVector,
)

@Composable
fun RootShellTv(
    onOpenProfileSwitcher: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenLogin: () -> Unit,
    pageContent: @Composable (index: Int, menuOpen: State<Boolean>, searchFocusSignal: State<Int>) -> Unit,
) {
    val l10n = appStrings()
    val context = LocalContext.current
    var selectedIndex by remember { mutableIntStateOf(0) }
    var navOpen by remember { mutableStateOf(false) }
    val menuOpenState = remember { mutableStateOf(false) }
    menuOpenState.value = navOpen
    val searchFocusSignal = remember { mutableIntStateOf(0) }
    var lastBackMs by remember { mutableLongStateOf(0L) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showSafeLogoutDialog by remember { mutableStateOf(false) }
    var loggingOutSaving by remember { mutableStateOf<Boolean?>(null) }

    val authCubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val auth by authCubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }
    val activeProfile = remember {
        if (sl.isRegistered<ViewerProfileStore>()) sl<ViewerProfileStore>() else null
    }?.active?.collectAsState()?.value
    val scope = rememberCoroutineScope()

    val railWidth by animateDpAsState(
        targetValue = if (navOpen) NAV_EXPANDED_WIDTH else NAV_COLLAPSED_WIDTH,
        animationSpec = tween(durationMillis = 260),
        label = "tv_rail_width",
    )

    val railItems = remember(l10n) {
        listOf(
            TvRailItem(0, l10n.home, Icons.Outlined.Home),
            TvRailItem(1, l10n.search, Icons.Outlined.Search),
            TvRailItem(2, l10n.myList, Icons.Outlined.BookmarkBorder),
            TvRailItem(3, l10n.downloads, Icons.Outlined.Download),
            TvRailItem(4, l10n.schedule, Icons.Outlined.CalendarMonth),
            TvRailItem(5, l10n.settingsTitle, Icons.Outlined.Settings),
        )
    }

    val contentFocusRequester = remember { FocusRequester() }
    val railRequesters = remember { List(railItems.size) { FocusRequester() } }

    BackHandler {
        if (navOpen) {
            navOpen = false
            runCatching { contentFocusRequester.requestFocus() }
            return@BackHandler
        }
        val now = System.currentTimeMillis()
        if (now - lastBackMs < 2_000L) {
            (context as? Activity)?.finish()
        } else {
            lastBackMs = now
            GlobalMessenger.showGlobalSnack(l10n.pressBackAgainToExit)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionLeft -> if (!navOpen) {
                            navOpen = true
                            runCatching { railRequesters[selectedIndex].requestFocus() }
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionRight -> if (navOpen) {
                            navOpen = false
                            runCatching { contentFocusRequester.requestFocus() }
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                false
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = TvShellTab.DOCK_INSET)
                .focusRequester(contentFocusRequester)
                .onFocusChanged { if (it.hasFocus) navOpen = false },
        ) {
            TvShellTabScope(activeIndex = selectedIndex, menuOpen = menuOpenState) {
                pageContent(selectedIndex, menuOpenState, searchFocusSignal)
            }
        }

        if (navOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
            )
        }

        Column(
            modifier = Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            AppColors.bg.copy(alpha = if (navOpen) 0.96f else 0.88f),
                            AppColors.bg.copy(alpha = if (navOpen) 0.85f else 0.0f),
                        ),
                    ),
                )
                .onFocusChanged { if (it.hasFocus) navOpen = true }
                .padding(vertical = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .padding(start = RAIL_H_PAD)
                    .alpha(if (navOpen) 1f else 0f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZangetsuVectorMark(size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = AppConfig.APP_NAME,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Spacer(Modifier.weight(1f))

            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                val avatarName = if (auth.isLoggedIn) {
                    activeProfile?.name ?: auth.displayName
                } else {
                    l10n.signIn
                }
                val avatarUrl = activeProfile?.photoUrl ?: auth.avatarUrl
                Box(modifier = Modifier.padding(horizontal = RAIL_H_PAD)) {
                    TvFocusable(
                        variant = TvFocusVariant.NONE,
                        semanticLabel = avatarName,
                        onTap = {
                            if (auth.isLoggedIn) showProfileDialog = true else onOpenLogin()
                        },
                        modifier = Modifier.testTag("tv_nav_avatar"),
                    ) { focused ->
                        Row(
                            modifier = Modifier.height(42.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(ICON_SLOT_WIDTH)
                                    .clip(CircleShape)
                                    .border(
                                        width = 2.dp,
                                        color = if (focused) Color.White else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .background(AppColors.surface2),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!avatarUrl.isNullOrEmpty()) {
                                    AsyncImage(
                                        model = avatarUrl,
                                        contentDescription = avatarName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.PersonOutline,
                                        contentDescription = avatarName,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            if (navOpen) {
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    text = avatarName,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                railItems.forEachIndexed { idx, item ->
                    val selected = idx == selectedIndex
                    TvFocusable(
                        variant = TvFocusVariant.NONE,
                        focusRequester = railRequesters[idx],
                        semanticLabel = item.label,
                        onTap = {
                            if (item.index == 1) searchFocusSignal.intValue++
                            selectedIndex = item.index
                            navOpen = false
                            runCatching { contentFocusRequester.requestFocus() }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 14.dp, top = 4.dp, bottom = 4.dp)
                            .testTag("tv_rail_item_${item.index}"),
                    ) { focused ->
                        val bg = when {
                            !navOpen -> Color.Transparent
                            focused -> Color.White.copy(alpha = 0.16f)
                            selected -> Color.White.copy(alpha = 0.07f)
                            else -> Color.Transparent
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clip(RoundedCornerShape(25.dp))
                                .background(bg),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.width(NAV_COLLAPSED_WIDTH - 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.label,
                                    tint = if (focused || selected) Color.White else Color.White.copy(alpha = 0.54f),
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                            if (navOpen) {
                                Text(
                                    text = item.label,
                                    color = if (focused) Color.White else Color.White.copy(alpha = 0.7f),
                                    fontSize = 16.sp,
                                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))
        }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            containerColor = AppColors.surface,
            title = { Text(l10n.changeProfile) },
            text = { Text(l10n.chooseWhoIsWatching) },
            confirmButton = {
                TextButton(onClick = {
                    showProfileDialog = false
                    onOpenProfileSwitcher()
                }) {
                    Text(l10n.change)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showProfileDialog = false }) {
                        Text(l10n.cancel)
                    }
                    TextButton(onClick = {
                        showProfileDialog = false
                        val c = authCubit ?: return@TextButton
                        if (hasLocalLibraryData() && !c.hasLiveSession) {
                            showSafeLogoutDialog = true
                        } else {
                            scope.launch {
                                loggingOutSaving = hasLocalLibraryData() && c.hasLiveSession
                                backupAndLogout()
                                loggingOutSaving = null
                            }
                        }
                    }) {
                        Text(l10n.logOut)
                    }
                }
            },
        )
    }

    if (showSafeLogoutDialog) {
        SafeLogoutConfirmDialog(
            onCancel = { showSafeLogoutDialog = false },
            onLogoutAnyway = {
                showSafeLogoutDialog = false
                scope.launch {
                    loggingOutSaving = false
                    authCubit?.logout()
                    loggingOutSaving = null
                }
            },
            onReconnectAndBackup = { showSafeLogoutDialog = false },
        )
    }

    loggingOutSaving?.let { saving ->
        LogoutProgressDialog(saving = saving)
    }
}
