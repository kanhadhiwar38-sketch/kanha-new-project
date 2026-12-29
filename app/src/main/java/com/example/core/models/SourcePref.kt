/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/source_pref.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Exact Kotlin port of `SourcePrefType` from `lib/core/models/source_pref.dart`.
 */
enum class SourcePrefType(val wireValue: String) {
    SWITCH_TOGGLE("switch"),
    CHECKBOX("checkbox"),
    LIST("list"),
    MULTI("multi"),
    TEXT("text"),
    /**
     * A preference kind we cannot draw. Routes the user to the extension's
     * native settings screen so no setting is ever silently dropped.
     */
    UNKNOWN("unknown"),
    ;

    companion object {
        fun fromWire(raw: Any?): SourcePrefType = when (raw) {
            "switch" -> SWITCH_TOGGLE
            "checkbox" -> CHECKBOX
            "list" -> LIST
            "multi" -> MULTI
            "text" -> TEXT
            else -> UNKNOWN
        }
    }
}

/**
 * Exact Kotlin port of `SourcePref` from `lib/core/models/source_pref.dart`.
 *
 * One setting an Aniyomi or Mihon extension declares for itself via
 * `SourcePrefsCodec` maps.
 */
data class SourcePref(
    val key: String,
    val type: SourcePrefType,
    val title: String,
    val summary: String = "",
    /**
     * Boolean for switch/checkbox, String for list/text, List<String> for
     * multi-select, or `null` when unset.
     */
    val value: Any? = null,
    /** Display labels and stored values for single/multi list preferences. */
    val entries: List<String> = emptyList(),
    val values: List<String> = emptyList(),
) {
    val asBool: Boolean
        get() = value == true

    val asText: String
        get() = value as? String ?: ""

    val asList: List<String>
        get() = (value as? List<*>)?.map { it.toString() } ?: emptyList()

    /** The label for the currently stored value of a single-choice list, or `""`. */
    val selectedEntry: String
        get() {
            val i = values.indexOf(asText)
            return if (i in entries.indices) entries[i] else ""
        }

    val drawable: Boolean
        get() = type != SourcePrefType.UNKNOWN

    companion object {
        /**
         * Never throws. A malformed entry (or missing key) becomes
         * [SourcePrefType.UNKNOWN] so the UI routes to the native screen.
         */
        fun fromMap(m: Map<*, *>): SourcePref {
            fun strings(v: Any?): List<String> =
                (v as? List<*>)?.map { it.toString() } ?: emptyList()

            val parsedType = SourcePrefType.fromWire(m["type"])
            val key = m["key"] as? String ?: ""
            return SourcePref(
                key = key,
                type = if (key.isEmpty()) SourcePrefType.UNKNOWN else parsedType,
                title = m["title"] as? String ?: "",
                summary = m["summary"] as? String ?: "",
                value = when (parsedType) {
                    SourcePrefType.MULTI -> strings(m["value"])
                    else -> m["value"]
                },
                entries = strings(m["entries"]),
                values = strings(m["values"]),
            )
        }

        /** Whether the app has at least one drawable row to show for this page. */
        fun canDrawAny(prefs: List<SourcePref>?): Boolean =
            prefs != null && prefs.any { it.drawable }

        /** Whether some row cannot be drawn and needs a fallback to native settings. */
        fun hasUndrawable(prefs: List<SourcePref>?): Boolean =
            prefs != null && prefs.any { !it.drawable }

        fun listFrom(raw: Any?): List<SourcePref> {
            if (raw !is List<*>) return emptyList()
            return raw.mapNotNull { entry ->
                if (entry is Map<*, *>) fromMap(entry) else null
            }
        }
    }
}
