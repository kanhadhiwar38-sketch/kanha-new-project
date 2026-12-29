/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/playback/list_status_store.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.playback

import com.example.core.hive.SafeBox
import com.example.core.hive.hiveKey
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.models.MediaItem
import com.example.core.models.WatchStatus
import com.example.core.models.watchStatusFromName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local, device-side status for every title in My List, keyed by
 * `sourceId::id`. Kept in a separate box from `MyListStore` so a cloud pull
 * never wipes statuses. For anime the authoritative copy lives on AniList;
 * this is the local mirror that also covers movies and offline use.
 */
class ListStatusStore(
    private val currentProfileId: (() -> String?)? = null,
) {
    private val profileId: String
        get() = currentProfileId?.invoke() ?: DEFAULT_PROFILE_ID

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _revision = MutableStateFlow(0)

    /** Bumped on every change so My List can rebuild. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun keyOf(m: MediaItem): String =
        profileScopedKey(profileId, hiveKey("${m.sourceId}::${m.id}"))

    fun statusOf(m: MediaItem): WatchStatus? =
        watchStatusFromName(box[keyOf(m)] as? String)

    fun statusOfKey(key: String): WatchStatus? =
        watchStatusFromName(box[key] as? String)

    suspend fun setStatus(m: MediaItem, status: WatchStatus) {
        box.put(keyOf(m), status.key)
        _revision.value += 1
    }

    suspend fun setStatusKey(key: String, status: WatchStatus) {
        box.put(key, status.key)
        _revision.value += 1
    }

    suspend fun remove(m: MediaItem) {
        box.delete(keyOf(m))
        _revision.value += 1
    }

    /**
     * Hydrate the local mirror from a persisted status name (used when a cloud
     * pull carries a status). Does NOT bump [revision] — the pull triggers a
     * single My List refresh once it finishes. A `null` name clears the entry.
     */
    suspend fun setStatusRaw(key: String, name: String?) {
        if (name == null) {
            box.delete(key)
        } else {
            box.put(key, name)
        }
    }

    companion object {
        const val BOX_NAME = "list_status"
        private const val DEFAULT_PROFILE_ID = "default"

        /**
         * Hook for `profileScopedKey` until `lib/core/profiles/profile_scope.dart` lands.
         * Default implementation matches `profile_scope.dart` byte-for-byte.
         */
        @Volatile
        var profileScopedKey: (profileId: String, legacyKey: String) -> String =
            { pid, legacyKey ->
                if (pid == DEFAULT_PROFILE_ID) {
                    legacyKey
                } else {
                    val prefix = "p:${hiveKey(pid, maxBytes = 96)}::"
                    val remaining = 255 - prefix.toByteArray(Charsets.UTF_8).size
                    "$prefix${hiveKey(legacyKey, maxBytes = remaining)}"
                }
            }

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
