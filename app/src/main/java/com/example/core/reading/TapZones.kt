/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/tap_zones.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.json.JSONArray
import org.json.JSONObject

/** Everything tapping a zone in the manga reader can trigger. */
enum class ReaderAction(
    val wireName: String,
    val label: String,
) {
    NONE("none", "Nothing"),
    NEXT_PAGE("nextPage", "Next page"),
    PREV_PAGE("prevPage", "Previous page"),
    TOGGLE_MENU("toggleMenu", "Show/hide controls"),
    SCROLL_UP("scrollUp", "Scroll up"),
    SCROLL_DOWN("scrollDown", "Scroll down"),
    NEXT_CHAPTER("nextChapter", "Next chapter"),
    PREV_CHAPTER("prevChapter", "Previous chapter"),
    ;

    /**
     * Paging is the only action that reverses meaning in right-to-left reading,
     * so it's the only thing [TapZoneLayout.actionAt] mirrors.
     */
    val isPaging: Boolean
        get() = this == NEXT_PAGE || this == PREV_PAGE

    val mirrored: ReaderAction
        get() = when (this) {
            NEXT_PAGE -> PREV_PAGE
            PREV_PAGE -> NEXT_PAGE
            else -> this
        }

    companion object {
        fun fromWire(value: String?): ReaderAction =
            entries.firstOrNull { it.wireName == value || it.name == value } ?: NONE
    }
}

/**
 * One rectangle of the page and what tapping it does.
 *
 * [bounds] is normalized `0..1` on both axes so a layout is independent of
 * screen size, orientation, and device.
 */
data class TapZone(
    val bounds: Rect,
    val action: ReaderAction,
) {
    fun contains(normalised: Offset): Boolean =
        normalised.x >= bounds.left &&
            normalised.x < bounds.right &&
            normalised.y >= bounds.top &&
            normalised.y < bounds.bottom

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("l", bounds.left.toDouble())
        put("t", bounds.top.toDouble())
        put("r", bounds.right.toDouble())
        put("b", bounds.bottom.toDouble())
        put("a", action.wireName)
    }

    fun toJson(): Map<String, Any?> = linkedMapOf(
        "l" to bounds.left.toDouble(),
        "t" to bounds.top.toDouble(),
        "r" to bounds.right.toDouble(),
        "b" to bounds.bottom.toDouble(),
        "a" to action.wireName,
    )

    companion object {
        fun fromJson(raw: Any?): TapZone? = when (raw) {
            is JSONObject -> fromParts(
                l = raw.opt("l"),
                t = raw.opt("t"),
                r = raw.opt("r"),
                b = raw.opt("b"),
                a = raw.optString("a"),
            )
            is Map<*, *> -> fromParts(
                l = raw["l"],
                t = raw["t"],
                r = raw["r"],
                b = raw["b"],
                a = raw["a"] as? String,
            )
            else -> null
        }

        private fun fromParts(
            l: Any?,
            t: Any?,
            r: Any?,
            b: Any?,
            a: String?,
        ): TapZone? {
            val left = (l as? Number)?.toFloat() ?: return null
            val top = (t as? Number)?.toFloat() ?: return null
            val right = (r as? Number)?.toFloat() ?: return null
            val bottom = (b as? Number)?.toFloat() ?: return null
            if (right <= left || bottom <= top) return null
            return TapZone(
                bounds = Rect(left = left, top = top, right = right, bottom = bottom),
                action = ReaderAction.fromWire(a),
            )
        }
    }
}

/** The set of tap zones for one reading mode. */
data class TapZoneLayout(
    val id: String,
    val name: String,
    val zones: List<TapZone>,
) {
    /**
     * Action for a tap at [normalised] (`0..1` on both axes).
     *
     * Searched last-to-first so overlapping zones added later sit on top.
     * [rtl] mirrors paging only — "scroll down" still means down.
     */
    fun actionAt(normalised: Offset, rtl: Boolean = false): ReaderAction {
        for (i in zones.indices.reversed()) {
            if (zones[i].contains(normalised)) {
                val a = zones[i].action
                return if (rtl && a.isPaging) a.mirrored else a
            }
        }
        return ReaderAction.NONE
    }

    fun withZoneAction(index: Int, action: ReaderAction): TapZoneLayout {
        if (index !in zones.indices) return this
        return copy(
            zones = zones.mapIndexed { i, zone ->
                if (i == index) zone.copy(action = action) else zone
            },
        )
    }

    fun toJsonString(): String {
        val arr = JSONArray()
        for (z in zones) arr.put(z.toJsonObject())
        return JSONObject().apply {
            put("id", id)
            put("zones", arr)
        }.toString()
    }

    companion object {
        const val PAGED = "paged"
        const val WEBTOON = "webtoon"
        val IDS: List<String> = listOf(PAGED, WEBTOON)

        private val DEFAULT_PAGED = TapZoneLayout(
            id = PAGED,
            name = "Paged",
            zones = listOf(
                TapZone(Rect(0f, 0f, 0.33f, 1f), ReaderAction.PREV_PAGE),
                TapZone(Rect(0.33f, 0f, 0.67f, 1f), ReaderAction.TOGGLE_MENU),
                TapZone(Rect(0.67f, 0f, 1f, 1f), ReaderAction.NEXT_PAGE),
            ),
        )

        private val DEFAULT_WEBTOON = TapZoneLayout(
            id = WEBTOON,
            name = "Webtoon",
            zones = listOf(
                TapZone(Rect(0f, 0f, 1f, 0.33f), ReaderAction.SCROLL_UP),
                TapZone(Rect(0f, 0.33f, 1f, 0.67f), ReaderAction.TOGGLE_MENU),
                TapZone(Rect(0f, 0.67f, 1f, 1f), ReaderAction.SCROLL_DOWN),
            ),
        )

        fun defaultFor(id: String): TapZoneLayout = when (id) {
            WEBTOON -> DEFAULT_WEBTOON
            else -> DEFAULT_PAGED
        }

        /**
         * Parses a saved layout, falling back to [defaultFor] if missing,
         * corrupt, or empty.
         */
        fun fromJsonString(raw: String?, id: String): TapZoneLayout {
            if (raw.isNullOrEmpty()) return defaultFor(id)
            return try {
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("zones") ?: return defaultFor(id)
                val zones = buildList {
                    for (i in 0 until arr.length()) {
                        TapZone.fromJson(arr.opt(i))?.let(::add)
                    }
                }
                if (zones.isEmpty()) defaultFor(id)
                else TapZoneLayout(id = id, name = defaultFor(id).name, zones = zones)
            } catch (_: Exception) {
                defaultFor(id)
            }
        }

        /** Maps `'ltr' | 'rtl' | 'vertical' | 'vertical_paged' | 'webtoon'` to a layout id. */
        fun idForReadingMode(mode: String): String = when (mode) {
            "vertical", "webtoon", "vertical_paged" -> WEBTOON
            else -> PAGED
        }
    }
}
