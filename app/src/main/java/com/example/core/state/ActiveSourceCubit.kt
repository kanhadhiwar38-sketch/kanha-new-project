/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/state/active_source_cubit.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.state

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Minimal key-value backing store for [ActiveSourceCubit], allowing
 * [SharedPreferences] in production and in-memory maps in unit tests.
 */
interface ActiveSourceStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

/** [ActiveSourceStore] backed by Android [SharedPreferences]. */
class SharedPrefsActiveSourceStore(
    private val prefs: SharedPreferences,
) : ActiveSourceStore {
    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/**
 * Exact Kotlin port of `ActiveSourceCubit` from
 * `lib/core/state/active_source_cubit.dart`.
 *
 * Holds the id of the currently-active content source (e.g. `'allanime'`,
 * `'netmirror_pv'`) and persists it so the user's pick survives restarts.
 *
 * The chosen id is written to `app_prefs` SharedPreferences on every change
 * and read back at construction. If the saved id is no longer valid (the
 * provider was disabled or uninstalled), it falls back to [fallback] so the
 * app never boots pointing at a source that isn't loaded.
 */
class ActiveSourceCubit(
    private val store: ActiveSourceStore? = null,
    private val fallback: String = "allanime",
    valid: Set<String>? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val ownsScope: Boolean = true,
) {
    private val _state = MutableStateFlow(restore(store, fallback, valid))
    val stateFlow: StateFlow<String> = _state.asStateFlow()

    /** Current active source id (matches Cubit `.state`). */
    val state: String
        get() = _state.value

    private var pending: Boolean = false
    private var giveUpJob: Job? = null
    private var closed: Boolean = false

    /**
     * True while a saved Mihon/Aniyomi/Stremio/Nuvio pick is still waiting for
     * its source to load. Home holds its fetch until then, so nothing wrong
     * flashes.
     */
    val restoring: Boolean
        get() = pending

    /** Called once the awaited source has loaded (Home reloads from here). */
    var onRestored: (() -> Unit)? = null

    init {
        // A saved Mihon/Aniyomi pick isn't "valid" yet at boot because those
        // sources load a moment later. Keep it (no flash of the fallback) and
        // wait; reapplySaved confirms it, or we give up after a while.
        val saved = store?.getString(KEY)
        if (saved != null && saved == _state.value && valid != null && !valid.contains(saved)) {
            pending = true
            giveUpJob = scope.launch {
                delay(GIVE_UP_TIMEOUT_MS)
                if (!pending || closed) return@launch
                pending = false
                Log.d(TAG, "[active-source] \"$saved\" never loaded -> fallback")
                _state.value = fallback
            }
        }
    }

    fun setSource(id: String) {
        pending = false // the user picked something; stop waiting
        giveUpJob?.cancel()
        giveUpJob = null
        if (id == _state.value) return
        _state.value = id
        // Fire-and-forget; SharedPreferences.apply() preserves ordering.
        store?.putString(KEY, id)
    }

    /**
     * Re-applies the persisted pick when it becomes valid *after* boot.
     *
     * Aniyomi sources load asynchronously, so a saved `ani:` source isn't in
     * the valid set when [restore] runs at construction — we fall back to a JS
     * source then. Once the extensions register, the boot step calls this so
     * the user's actual pick is honored instead of the fallback. Returns true
     * if it changed (or confirmed a pending boot restore).
     */
    fun reapplySaved(isNowValid: (String) -> Boolean): Boolean {
        val saved = store?.getString(KEY)
        if (pending && saved != null && saved == _state.value && isNowValid(saved)) {
            pending = false
            giveUpJob?.cancel()
            giveUpJob = null
            Log.d(TAG, "[active-source] reapplySaved · \"$saved\" loaded")
            onRestored?.callIfSet()
            return true // state is already right
        }
        if (saved.isNullOrEmpty() || saved == _state.value) {
            Log.d(
                TAG,
                "[active-source] reapplySaved · skip " +
                    "(saved=\"$saved\" current=\"${_state.value}\" same=${saved == _state.value})",
            )
            return false
        }
        if (!isNowValid(saved)) {
            Log.d(TAG, "[active-source] reapplySaved · \"$saved\" not yet valid")
            return false
        }
        Log.d(TAG, "[active-source] reapplySaved · \"$saved\" -> applied")
        _state.value = saved
        return true
    }

    fun close() {
        closed = true
        giveUpJob?.cancel()
        giveUpJob = null
        if (ownsScope) {
            scope.cancel()
        }
    }

    private fun (() -> Unit)?.callIfSet() {
        this?.invoke()
    }

    companion object {
        private const val TAG = "ActiveSourceCubit"
        const val BOX_NAME = "app_prefs"
        private const val KEY = "active_source"
        private const val GIVE_UP_TIMEOUT_MS = 12_000L
        private val SLOW_LOADING = listOf("mihon:", "ani:")
        private val NUVIO_TARGET_REGEX = Regex("^(nuvio|nuvio_repo):([0-9a-f]{32})$")

        /**
         * Hook for `isNuvioId` until `lib/core/nuvio/nuvio_models.dart` is
         * migrated. Default matches upstream `nuvio_models.dart` verbatim.
         */
        var nuvioIdMatcher: (String) -> Boolean = { id ->
            id == "nuvio" || NUVIO_TARGET_REGEX.matches(id)
        }

        /**
         * Opens the `app_prefs` [SharedPreferences] store. Replaces Hive's
         * `openBoxSafely(boxName)` during app bootstrap.
         */
        fun init(context: Context): ActiveSourceStore =
            SharedPrefsActiveSourceStore(
                context.applicationContext.getSharedPreferences(BOX_NAME, Context.MODE_PRIVATE),
            )

        private fun restore(
            store: ActiveSourceStore?,
            fallback: String,
            valid: Set<String>?,
        ): String {
            val saved = store?.getString(KEY)
            if (!saved.isNullOrEmpty() && (
                    valid == null ||
                        valid.contains(saved) ||
                        SLOW_LOADING.any { saved.startsWith(it) } ||
                        saved == "stremio" ||
                        nuvioIdMatcher(saved)
                    )
            ) {
                Log.d(
                    TAG,
                    "[active-source] _restore · saved=\"$saved\" -> kept " +
                        "(valid=${valid?.size ?: "any"})",
                )
                return saved
            }
            Log.d(
                TAG,
                "[active-source] _restore · saved=\"$saved\" -> fallback=\"$fallback\" " +
                    "(valid=${valid?.size ?: "any"} validSet=${valid?.take(5)})",
            )
            return fallback
        }
    }
}
