/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/lnreader/lnreader_extension_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.lnreader

import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import org.json.JSONArray

/**
 * Metadata entry from an LNReader plugin index (`plugins.min.json`).
 */
data class LnReaderPluginMeta(
    val id: String,
    val name: String,
    val site: String,
    val lang: String,
    val version: String,
    val url: String,
    val iconUrl: String,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id,
        "name" to name,
        "site" to site,
        "lang" to lang,
        "version" to version,
        "url" to url,
        "iconUrl" to iconUrl,
    )

    companion object {
        fun fromMap(j: Map<*, *>): LnReaderPluginMeta = LnReaderPluginMeta(
            id = j["id"] as? String ?: "",
            name = j["name"] as? String ?: "",
            site = j["site"] as? String ?: "",
            lang = j["lang"] as? String ?: "",
            version = j["version"] as? String ?: "",
            url = j["url"] as? String ?: "",
            iconUrl = j["iconUrl"] as? String ?: "",
        )
    }
}

/**
 * Fetches user-added LNReader plugin indexes and stores installed CommonJS plugin
 * sources inside the `lnreader_plugins` [SafeBox].
 */
class LnReaderExtensionService(
    private val httpGet: suspend (url: String) -> String,
    private val boxProvider: (() -> SafeBox)? = null,
) {
    private val box: SafeBox
        get() = boxProvider?.invoke() ?: openBoxSafelyBlocking(BOX_NAME)

    suspend fun fetchIndex(indexUrl: String): List<LnReaderPluginMeta> {
        val body = httpGet(indexUrl)
        val arr = JSONArray(body)
        val out = ArrayList<LnReaderPluginMeta>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val map = linkedMapOf<String, Any?>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.opt(k)
                map[k] = if (v === org.json.JSONObject.NULL) null else v
            }
            out.add(LnReaderPluginMeta.fromMap(map))
        }
        return out
    }

    suspend fun install(meta: LnReaderPluginMeta) {
        val js = httpGet(meta.url)
        if (js.trim().isEmpty() || js.trimStart().startsWith("<")) {
            throw IllegalArgumentException("the download is not a plugin")
        }
        val stored = LinkedHashMap<String, Any?>(meta.toMap()).apply {
            put("js", js)
        }
        box.put(meta.id, stored)
    }

    fun installed(): List<LnReaderPluginMeta> {
        if (!isBoxOpen(BOX_NAME) && boxProvider == null) return emptyList()
        return box.values.mapNotNull { value ->
            (value as? Map<*, *>)?.let(LnReaderPluginMeta::fromMap)
        }
    }

    fun uninstall(id: String) {
        box.delete(id)
    }

    fun jsFor(id: String): String? {
        val entry = box.get(id) as? Map<*, *> ?: return null
        return entry["js"] as? String
    }

    companion object {
        const val BOX_NAME = "lnreader_plugins"
    }
}
