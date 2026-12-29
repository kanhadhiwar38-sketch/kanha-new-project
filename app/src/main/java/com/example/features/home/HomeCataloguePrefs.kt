/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/home_catalogue_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.mode.ContentMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which top-level catalogue the user wants to browse on Home. */
enum class HomeCatalogueKind {
    METADATA,
    SOURCE,
    STREMIO,
    ;

    val wireName: String get() = name.lowercase()
}

typealias HomeCatalogueSelection = HomeCatalogueKind

/**
 * Remembers whether Home renders metadata rows, an installed source's catalogue,
 * or installed Stremio addon catalogues.
 */
object HomeCataloguePrefs {
    const val BOX_NAME: String = "app_prefs"
    private const val MODE_KEY = "homeCatalogueMode"
    private const val SOURCE_ID_KEY = "homeCatalogueSourceId"

    private val _sourceSelection = MutableStateFlow(false)
    val sourceSelection: StateFlow<Boolean> = _sourceSelection.asStateFlow()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun boxOrNull() = if (isBoxOpen(BOX_NAME)) openBoxSafelyBlocking(BOX_NAME) else null

    private fun savedKind(): String {
        val value = boxOrNull()?.get(MODE_KEY)
        return if (value is String && value.isNotEmpty()) value else "metadata"
    }

    val catalogueKind: HomeCatalogueKind
        get() = when (savedKind()) {
            "source" -> HomeCatalogueKind.SOURCE
            "stremio" -> HomeCatalogueKind.STREMIO
            else -> HomeCatalogueKind.METADATA
        }

    val sourceSelected: Boolean
        get() = catalogueKind == HomeCatalogueKind.SOURCE

    val stremioSelected: Boolean
        get() = catalogueKind == HomeCatalogueKind.STREMIO

    val catalogueShown: Boolean
        get() = catalogueKind != HomeCatalogueKind.METADATA

    private fun keyFor(mode: ContentMode): String = "$SOURCE_ID_KEY.${mode.wireName}"

    fun sourceIdFor(mode: ContentMode): String? {
        val box = boxOrNull() ?: return null
        if (stremioSelected) return "stremio"
        val id = box[keyFor(mode)]
        if (id is String && id.isNotEmpty()) return id
        return sourceId
    }

    /** Legacy single slot: pre-split installs only. */
    val sourceId: String?
        get() {
            val id = boxOrNull()?.get(SOURCE_ID_KEY)
            return if (id is String && id.isNotEmpty()) id else null
        }

    fun refreshFromStore() {
        _sourceSelection.value = sourceSelected
    }

    fun setCatalogue(mode: ContentMode, kind: HomeCatalogueKind) {
        val box = boxOrNull() ?: return
        box.put(MODE_KEY, kind.wireName)
        changed()
    }

    fun setSourceSelected(selected: Boolean) {
        val box = boxOrNull() ?: return
        box.put(MODE_KEY, if (selected) "source" else "metadata")
        changed()
    }

    fun setSourceIdFor(mode: ContentMode, id: String) {
        val box = boxOrNull() ?: return
        if (id.isEmpty()) return
        if (id == "stremio") {
            box.put(MODE_KEY, "stremio")
            changed()
            return
        }
        putSourceId(mode, id)
        if (stremioSelected) {
            box.put(MODE_KEY, "source")
        }
        changed()
    }

    fun setSourceId(id: String) {
        val box = boxOrNull() ?: return
        if (id.isEmpty()) return
        box.put(SOURCE_ID_KEY, id)
    }

    private fun putSourceId(mode: ContentMode, id: String) {
        val box = boxOrNull() ?: return
        box.put(keyFor(mode), id)
        box.delete(SOURCE_ID_KEY)
    }

    private fun changed() {
        _sourceSelection.value = sourceSelected
        _revision.value += 1
    }
}
