/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_filters.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import org.json.JSONArray
import org.json.JSONObject

/**
 * Base type for all Aniyomi filter elements mirroring the native `AnimeFilter`
 * hierarchy and positional round-trip JSON selection format.
 */
sealed class AniyomiFilter {
    abstract val name: String
}

data class AniyomiHeader(
    override val name: String,
) : AniyomiFilter()

data class AniyomiSeparator(
    override val name: String,
) : AniyomiFilter()

class AniyomiSelect(
    override val name: String,
    val values: List<String>,
    var state: Int,
) : AniyomiFilter()

class AniyomiText(
    override val name: String,
    var state: String,
) : AniyomiFilter()

class AniyomiCheckBox(
    override val name: String,
    var state: Boolean,
) : AniyomiFilter()

class AniyomiTriState(
    override val name: String,
    /** 0 = ignore, 1 = include, 2 = exclude */
    var state: Int,
) : AniyomiFilter() {
    val isIgnored: Boolean get() = state == 0
    val isIncluded: Boolean get() = state == 1
    val isExcluded: Boolean get() = state == 2
}

class AniyomiGroup(
    override val name: String,
    val children: List<AniyomiFilter>,
) : AniyomiFilter()

class AniyomiSort(
    override val name: String,
    val values: List<String>,
    var index: Int?,
    var ascending: Boolean,
) : AniyomiFilter()

/**
 * Utilities for converting between the native bridge JSON and typed [AniyomiFilter] trees.
 */
object AniyomiFilters {

    fun parse(jsonStr: String): List<AniyomiFilter> {
        if (jsonStr.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(jsonStr)
            parseList(arr)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseList(arr: JSONArray): List<AniyomiFilter> {
        val result = ArrayList<AniyomiFilter>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseElement(item)?.let(result::add)
        }
        return result
    }

    private fun parseElement(e: JSONObject): AniyomiFilter? {
        val type = e.optString("type", "")
        val name = e.optString("name", "")
        return when (type) {
            "header" -> AniyomiHeader(name = name)
            "separator" -> AniyomiSeparator(name = name)
            "select" -> {
                val vals = stringList(e.optJSONArray("values"))
                var state = e.optInt("state", 0)
                if (vals.isEmpty() || state < 0 || state >= vals.size) {
                    state = 0
                }
                AniyomiSelect(name = name, values = vals, state = state)
            }
            "text" -> AniyomiText(
                name = name,
                state = if (e.isNull("state")) "" else e.optString("state", ""),
            )
            "checkbox" -> AniyomiCheckBox(
                name = name,
                state = e.optBoolean("state", false),
            )
            "tristate" -> AniyomiTriState(
                name = name,
                state = e.optInt("state", 0),
            )
            "sort" -> {
                val stateObj = e.optJSONObject("state")
                var index: Int? = if (stateObj != null && !stateObj.isNull("index")) {
                    stateObj.optInt("index")
                } else {
                    null
                }
                val ascending = stateObj?.optBoolean("ascending", true) ?: true
                val sortVals = stringList(e.optJSONArray("values"))
                if (index != null && (sortVals.isEmpty() || index < 0 || index >= sortVals.size)) {
                    index = null
                }
                AniyomiSort(
                    name = name,
                    values = sortVals,
                    index = index,
                    ascending = ascending,
                )
            }
            "group" -> {
                val rawChildren = e.optJSONArray("filters")
                val children = if (rawChildren != null) parseList(rawChildren) else emptyList()
                AniyomiGroup(name = name, children = children)
            }
            else -> null
        }
    }

    private fun stringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx -> arr.opt(idx)?.toString() ?: "" }
    }

    /** Serialises [list] to a selection JSON string consumed by native `applySelectionJson`. */
    fun toSelectionJson(list: List<AniyomiFilter>): String {
        val arr = JSONArray()
        for (f in list) {
            arr.put(encode(f))
        }
        return arr.toString()
    }

    private fun encode(f: AniyomiFilter): JSONObject {
        val obj = JSONObject()
        obj.put("name", f.name)
        when (f) {
            is AniyomiHeader -> obj.put("type", "header")
            is AniyomiSeparator -> obj.put("type", "separator")
            is AniyomiSelect -> {
                obj.put("type", "select")
                obj.put("values", JSONArray(f.values))
                obj.put("state", f.state)
            }
            is AniyomiText -> {
                obj.put("type", "text")
                obj.put("state", f.state)
            }
            is AniyomiCheckBox -> {
                obj.put("type", "checkbox")
                obj.put("state", f.state)
            }
            is AniyomiTriState -> {
                obj.put("type", "tristate")
                obj.put("state", f.state)
            }
            is AniyomiSort -> {
                obj.put("type", "sort")
                obj.put("values", JSONArray(f.values))
                if (f.index != null) {
                    obj.put(
                        "state",
                        JSONObject()
                            .put("index", f.index)
                            .put("ascending", f.ascending),
                    )
                } else {
                    obj.put("state", JSONObject.NULL)
                }
            }
            is AniyomiGroup -> {
                obj.put("type", "group")
                val children = JSONArray()
                for (c in f.children) {
                    children.put(encode(c))
                }
                obj.put("filters", children)
            }
        }
        return obj
    }
}
