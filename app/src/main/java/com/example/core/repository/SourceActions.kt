/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/repository/source_actions.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.repository

import com.example.core.models.SourcePref
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout

/**
 * Resolution outcome of [SourceActions.resolveExtensionSettingsMode].
 */
sealed class ExtensionSettingsResolution {
    data class InApp(
        val prefs: List<SourcePref>,
        val hasNativeFallback: Boolean,
    ) : ExtensionSettingsResolution()

    data object NativeOnly : ExtensionSettingsResolution()
}

/**
 * Hook interface wiring [SourceActions] to ecosystem services (`ani:`,
 * `mihon:`, `cs:`, `mg:`, JS providers) and WebView launcher once those
 * modules are migrated.
 */
interface SourceActionsDelegate {
    fun baseUrlFor(sourceId: String): String?
    fun displayNameFor(sourceId: String): String
    suspend fun hasSourceSettings(sourceId: String): Boolean
    suspend fun resetCloudStreamData(pluginId: String): Boolean
    suspend fun openSourceWebView(url: String, title: String?)
    suspend fun resolveMihonChapterWebUrl(extensionId: Int, chapterUrl: String): String?
}

/**
 * Shared source-action helpers and URL-safety guards across Aniyomi (`ani:`),
 * Mihon (`mihon:`), CloudStream (`cs:`), Mangayomi (`mg:`), and JS sources.
 */
object SourceActions {
    private const val SETTINGS_READ_TIMEOUT_MS = 2_000L
    private val ANY_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    /** Hook wired to `ZmodeIds.sourceId` once `lib/core/zmode/zmode_ids.dart` lands. */
    @Volatile
    var zmodeSourceId: String = "zmode"

    /** Delegate wired in `Injector` once extension & source repositories land. */
    @Volatile
    var delegate: SourceActionsDelegate? = null

    /**
     * Whether [id] has its own settings screen to open.
     */
    suspend fun hasSourceSettings(id: String): Boolean =
        delegate?.hasSourceSettings(id) ?: false

    /**
     * Determines whether an extension's settings should render in-app (with or
     * without a native fallback row) or jump straight to the extension's own
     * native screen. Bounds preference reading to 2 s so slow extensions never
     * hang a tap.
     */
    suspend fun resolveExtensionSettingsMode(
        read: suspend () -> List<SourcePref>?,
    ): ExtensionSettingsResolution {
        val prefs = try {
            withTimeout(SETTINGS_READ_TIMEOUT_MS) { read() }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        if (!SourcePref.canDrawAny(prefs)) {
            return ExtensionSettingsResolution.NativeOnly
        }
        return ExtensionSettingsResolution.InApp(
            prefs = prefs!!,
            hasNativeFallback = SourcePref.hasUndrawable(prefs),
        )
    }

    /**
     * Whether [id]'s source can have its OWN saved state (settings + cookies)
     * reset. Only CloudStream (`cs:`) plugins expose resettable state here.
     */
    fun canResetSourceData(id: String): Boolean = id.startsWith("cs:")

    /**
     * Clears [id]'s own stored state. Returns true only when native side
     * reports something was cleared; always false for non-`cs:` sources.
     */
    suspend fun resetSourceData(id: String): Boolean {
        if (!id.startsWith("cs:")) return false
        return delegate?.resetCloudStreamData(id.substring(3)) ?: false
    }

    /**
     * The site to open for [sourceId], or null when there is none. The metadata
     * catalogue is excluded outright.
     */
    fun webViewUrlFor(sourceId: String): String? {
        if (sourceId == zmodeSourceId) return null
        val url = delegate?.baseUrlFor(sourceId)?.trim().orEmpty()
        return url.ifEmpty { null }
    }

    /** Opens the source's site in the in-app browser so the user can sign in. */
    suspend fun openSourceWebView(sourceId: String) {
        val url = webViewUrlFor(sourceId) ?: return
        val title = delegate?.displayNameFor(sourceId)
        delegate?.openSourceWebView(url, title)
    }

    /** Opens one http(s) page (chapter / episode) in the shared in-app browser. */
    suspend fun openUrlInSourceWebView(url: String, title: String? = null) {
        val u = url.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return
        delegate?.openSourceWebView(u, title)
    }

    /** The web page for one chapter/episode, or null when there isn't one. */
    fun chapterWebUrl(sourceId: String, chapterUrl: String): String? =
        joinChapterUrl(webViewUrlFor(sourceId), chapterUrl)

    /**
     * The page to actually OPEN for a chapter — asks Mihon extensions first
     * for dynamic slug URLs, falling back to [chapterWebUrl].
     */
    suspend fun resolveChapterWebUrl(sourceId: String, chapterUrl: String): String? {
        val fallback = chapterWebUrl(sourceId, chapterUrl)
        if (!sourceId.startsWith("mihon:")) return fallback
        val raw = sourceId.substring(6).toIntOrNull() ?: return fallback
        val asked = delegate?.resolveMihonChapterWebUrl(raw, chapterUrl)
        return asked ?: fallback
    }

    /**
     * Pure URL join refusing dangerous schemes (`javascript:`, `file:`,
     * `intent:`, etc.) so third-party extension keys can never reach a WebView.
     */
    fun joinChapterUrl(base: String?, chapterUrl: String): String? {
        val u = chapterUrl.trim()
        if (u.isEmpty()) return null
        if (u.startsWith("http://") || u.startsWith("https://")) return u
        if (ANY_SCHEME_REGEX.containsMatchIn(u)) return null
        val trimmedBase = base?.trim().orEmpty()
        if (trimmedBase.isEmpty()) return null
        var b = trimmedBase
        while (b.endsWith('/')) {
            b = b.substring(0, b.length - 1)
        }
        return if (u.startsWith('/')) "$b$u" else "$b/$u"
    }

    /** Whether a chapter has a page worth offering in browser. */
    fun canOpenInBrowser(sourceId: String, chapterUrl: String): Boolean =
        chapterWebUrl(sourceId, chapterUrl) != null
}
