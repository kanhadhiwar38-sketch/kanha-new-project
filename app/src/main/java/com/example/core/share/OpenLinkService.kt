/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/share/open_link_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.share

import android.net.Uri
import com.example.core.di.sl
import com.example.core.models.MediaItem
import com.example.core.repository.SourceRepository
import com.example.core.supabase.AuthRoute
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Navigation & UI callback seams for [OpenLinkService] until the respective
 * feature modules (`companion`, `auth`, `detail`, `player`, `zmode`) are migrated.
 */
interface OpenLinkNavigator {
    fun openRemoteCompanion(rawUri: String)
    fun openLocalVideo(request: LocalVideoLaunchRequest)
    fun openPairTv(code: String?, nonce: String?)
    fun openSendTrackersToTv(code: String?, nonce: String?)
    fun openDetail(item: MediaItem)
    fun showSnack(message: String)
}

object OpenLinkHooks {
    /** Canonical source id for metadata (`zmode:catalogue`), wired when `zmode` lands. */
    @Volatile
    var zmodeSourceId: String = "zmode"

    @Volatile
    var navigator: OpenLinkNavigator? = null
}

/**
 * Handles incoming share links (`zangetsu://open?...`), pairing links
 * (`zangetsu://pair?...` or `https://zangetsu.online/pair/...`), remote pairing
 * (`zangetsu-remote://remote`), and local video `ACTION_VIEW` URIs.
 */
class OpenLinkService(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val shellReady = CompletableDeferred<Unit>()

    fun markAppShellReady() {
        shellReady.complete(Unit)
    }

    fun onUriReceived(uri: Uri) {
        if (shellReady.isCompleted) {
            route(uri)
        } else {
            scope.launch {
                shellReady.await()
                route(uri)
            }
        }
    }

    fun route(uri: Uri) {
        val nav = OpenLinkHooks.navigator
        if (uri.scheme == "zangetsu-remote" && uri.host == "remote") {
            nav?.openRemoteCompanion(uri.toString())
            return
        }

        if (LocalVideoLink.matches(uri)) {
            nav?.openLocalVideo(LocalVideoLink.launchRequest(uri))
            return
        }

        val pair = PairLink.parse(uri)
        if (pair != null) {
            if (pair.authority != AuthRoute.active.authority) {
                nav?.showSnack("Update both devices and try pairing again.")
                return
            }
            if (pair.trackers) {
                nav?.openSendTrackersToTv(pair.code, pair.nonce)
            } else {
                nav?.openPairTv(pair.code, pair.nonce)
            }
            return
        }

        val item = ShareLink.parse(uri) ?: return
        if (!isSourceInstalled(item.sourceId)) {
            nav?.showSnack("That title's source isn't installed. Add it in Settings › Providers.")
            return
        }
        nav?.openDetail(item)
    }

    fun isSourceInstalled(sourceId: String): Boolean {
        if (sourceId == OpenLinkHooks.zmodeSourceId) return true
        return try {
            sl.getOrNull<SourceRepository>()?.hasSource(sourceId) ?: false
        } catch (_: Throwable) {
            false
        }
    }
}
