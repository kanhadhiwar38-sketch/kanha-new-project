/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_filters.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import org.json.JSONArray
import org.json.JSONObject

/**
 * Base type for all Mihon filter elements mirroring the native `Filter<*>`
 * hierarchy and positional selection JSON round-trip format.
 */
sealed class MihonFilter {
    abstract val name: String
}

data class MihonHeader(
    override val name: String,
) : MihonFilter()

data class MihonSeparator(
    override val name: String,
) : MihonFilter()

class MihonSelect(
    override val name: String,
    val values: List<String>,
    var state: Int,
) : MihonFilter()

class MihonText(
    override val name: String,
    var state: String,
) : MihonFilter()

class MihonCheckBox(
    override val name: String,
    var state: Boolean,
) : MihonFilter()

class MihonTriState(
    override val name: String,
    /** 0 = ignore, 1 = include, 2 = exclude */
    var state: Int,
) : MihonFilter() {
    val isIgnored: Boolean get() = state == 0
    val isIncluded: Boolean get() = state == 1
    val isExcluded: Boolean get() = state == 2
}

class MihonGroup(
    override val name: String,
    val children: List<MihonFilter>,
) : MihonFilter()

class MihonSort(
    override val name: String,
    val values: List<String>,
    var index: Int?,
    var ascending: Boolean,
) : MihonFilter()

/**
 * Utilities for converting between the native Mihon bridge JSON and typed [MihonFilter] trees.
 */
object MihonFilters {

    fun parse(jsonStr: String): List<MihonFilter> {
        if (jsonStr.isBlank()) return emptyList()
        return try {
            parseList(JSONArray(jsonStr))
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseList(arr: JSONArray): List<MihonFilter> {
        val result = ArrayList<MihonFilter>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseElement(item)?.let(result::add)
        }
        return result
    }

    private fun parseElement(e: JSONObject): MihonFilter? {
        val type = e.optString("type", "")
        val name = e.optString("name", "")
        return when (type) {
            "header" -> MihonHeader(name = name)
            "separator" -> MihonSeparator(name = name)
            "select" -> {
                val vals = stringList(e.optJSONArray("values"))
                var state = e.optInt("state", 0)
                if (vals.isEmpty() || state < 0 || state >= vals.size) {
                    state = 0
                }
                MihonSelect(name = name, values = vals, state = state)
            }
            "text" -> MihonText(
                name = name,
                state = if (e.isNull("state")) "" else e.optString("state", ""),
            )
            "checkbox" -> MihonCheckBox(
                name = name,
                state = e.optBoolean("state", false),
            )
            "tristate" -> MihonTriState(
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
                MihonSort(
                    name = name,
                    values = sortVals,
                    index = index,
                    ascending = ascending,
                )
            }
            "group" -> {
                val rawChildren = e.optJSONArray("filters")
                val children = if (rawChildren != null) parseList(rawChildren) else emptyList()
                MihonGroup(name = name, children = children)
            }
            else -> null
        }
    }

    private fun stringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx -> arr.opt(idx)?.toString() ?: "" }
    }

    fun toSelectionJson(list: List<MihonFilter>): String {
        val arr = JSONArray()
        for (f in list) {
            arr.put(encode(f))
        }
        return arr.toString()
    }

    private fun encode(f: MihonFilter): JSONObject {
        val obj = JSONObject()
        obj.put("name", f.name)
        when (f) {
            is MihonHeader -> obj.put("type", "header")
            is MihonSeparator -> obj.put("type", "separator")
            is MihonSelect -> {
                obj.put("type", "select")
                obj.put("values", JSONArray(f.values))
                obj.put("state", f.state)
            }
            is MihonText -> {
                obj.put("type", "text")
                obj.put("state", f.state)
            }
            is MihonCheckBox -> {
                obj.put("type", "checkbox")
                obj.put("state", f.state)
            }
            is MihonTriState -> {
                obj.put("type", "tristate")
                obj.put("state", f.state)
            }
            is MihonSort -> {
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
            is MihonGroup -> {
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
