/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mode/content_mode_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mode

import android.util.Log
import com.example.core.di.InjectorAppMode
import com.example.core.di.sl
import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.state.ActiveSourceCubit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Exact Kotlin port of `ContentModeCubit` from
 * `lib/core/mode/content_mode_cubit.dart`.
 *
 * App-wide content mode (`ANIME` | `MANGA` | `NOVEL`), persisted across
 * launches. Also remembers the active source separately per mode, so flipping
 * to Manga and back never disturbs the anime source selection.
 */
class ContentModeCubit private constructor(
    private val box: SafeBox,
    private val active: ActiveSourceCubit,
    initial: ContentMode,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _state = MutableStateFlow(initial)
    val stateFlow: StateFlow<ContentMode> = _state.asStateFlow()

    val state: ContentMode
        get() = _state.value

    /**
     * True if [id] is a currently-loaded source. `SourceRepository` is
     * registered in the injector *after* this cubit, so it's resolved lazily
     * via [loadedSourceIdsProvider]. When `null` (not registered yet), trusts
     * [id] rather than dropping a legitimate pick.
     */
    private fun sourceStillLoaded(id: String): Boolean {
        val loaded = loadedSourceIdsProvider?.invoke() ?: return true
        return loaded.any { it == id }
    }

    /**
     * No valid remembered source for [m] — don't leave a source from another
     * mode active. Keep the current pick if it already fits [m], otherwise
     * land on the first loaded source of the mode.
     */
    private fun fallBackToModeSource(m: ContentMode) {
        val loaded = loadedSourceIdsProvider?.invoke() ?: return
        if (sourceIdMatchesContentMode(active.state, m)) return // already fits — keep it
        for (id in loaded) {
            if (sourceIdMatchesContentMode(id, m)) {
                active.setSource(id)
                return
            }
        }
    }

    /**
     * Boot safety net: make the restored mode's active source belong to that
     * mode. Called once after `SourceRepository` is registered so a novel-mode
     * launch that restored an anime source self-corrects.
     */
    fun ensureSourceForMode() = fallBackToModeSource(_state.value)

    fun setMode(m: ContentMode) {
        if (m == _state.value) return

        // Capture outgoing mode/source BEFORE emitting or restoring anything —
        // reading after restore would park the incoming source under the
        // outgoing mode's key.
        val outgoingMode = _state.value
        val outgoingSource = active.state
        _state.value = m // update UI first; persistence below is fire-and-forget.

        // Restore the incoming mode's remembered source — but only if still loaded.
        val remembered = box.getString("src.${m.wireName}")
        if (!remembered.isNullOrEmpty() && sourceStillLoaded(remembered)) {
            active.setSource(remembered)
        } else {
            fallBackToModeSource(m)
        }

        // Fire-and-forget writes; each catches its own error so a failure never
        // blocks the other key's write.
        scope.launch {
            try {
                box.put("src.${outgoingMode.wireName}", outgoingSource)
            } catch (e: Exception) {
                Log.w(TAG, "[ContentModeCubit] failed to park $outgoingSource: ${e.message}")
            }
        }
        scope.launch {
            try {
                box.put(KEY_MODE, m.wireName)
            } catch (e: Exception) {
                Log.w(TAG, "[ContentModeCubit] failed to persist mode ${m.wireName}: ${e.message}")
            }
        }
    }

    companion object {
        private const val TAG = "ContentModeCubit"
        const val BOX_NAME = "content_mode"
        private const val KEY_MODE = "mode"

        /**
         * Lazy provider wired to `sl<SourceRepository>().loadedSources.map { it.id }`
         * once `lib/core/repository/source_repository.dart` is migrated.
         * Returning `null` indicates `SourceRepository` is not yet registered.
         */
        var loadedSourceIdsProvider: (() -> List<String>?)? = null

        suspend fun create(active: ActiveSourceCubit): ContentModeCubit {
            val box = openBoxSafely(BOX_NAME)
            return ContentModeCubit(box, active, restore(box))
        }

        private fun restore(box: SafeBox): ContentMode {
            // TV is video-only: a manga or novel mode saved earlier must not come back.
            if (sl.isRegistered<InjectorAppMode>() && sl.get<InjectorAppMode>().isTv) {
                return ContentMode.ANIME
            }
            val stored = box.getString(KEY_MODE) ?: return ContentMode.ANIME
            return ContentMode.entries.firstOrNull { it.wireName == stored } ?: ContentMode.ANIME
        }
    }
}
