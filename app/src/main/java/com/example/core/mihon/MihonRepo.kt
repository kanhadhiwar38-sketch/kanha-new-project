/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_repo.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import com.example.core.aniyomi.AniyomiRepo
import com.example.core.aniyomi.AniyomiRepoEntry
import com.example.core.aniyomi.AniyomiRepoSource
import com.example.core.aniyomi.githubMirrors
import com.example.core.di.sl
import com.example.core.hive.SourceIconStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Raised when a repo index was reachable but unusable (wrong format, invalid
 * JSON) or unreachable on every URL we tried.
 */
class MihonRepoException(override val message: String) : Exception(message) {
    override fun toString(): String = message
}

/**
 * Reads Mihon (manga) extension repository indexes (`index.pb`, `index.json`,
 * `index.min.json`) and maps them onto [AniyomiRepoEntry]s.
 */
object MihonRepo {
    private val INDEX_FILES = listOf(
        "index.pb",
        "index.json",
        "index.min.json",
    )

    fun parseIndex(
        json: String,
        repoBaseUrl: String,
    ): List<AniyomiRepoEntry> {
        val base = AniyomiRepo.normalizeBase(repoBaseUrl)
        val decoded: Any? = try {
            JSONTokener(json).nextValue()
        } catch (_: Throwable) {
            throw MihonRepoException("the repo index isn't valid JSON")
        }

        if (decoded is JSONArray) {
            return AniyomiRepo.parseIndex(json, repoBaseUrl = base)
        }

        if (decoded is JSONObject) {
            val extensionList = decoded.optJSONObject("extensionList")
            val raw = extensionList?.optJSONArray("extensions")
            if (raw != null) {
                val entries = ArrayList<AniyomiRepoEntry>(raw.length())
                for (i in 0 until raw.length()) {
                    val item = raw.opt(i)
                    val entry = entryFromJsonObject(item, base)
                    if (entry != null) entries.add(entry)
                }
                return entries
            }
        }

        throw MihonRepoException(
            "unrecognised repo index format — expected a Mihon index.json object " +
                "with extensionList.extensions, or a legacy index.min.json array",
        )
    }

    fun parsePbIndex(
        bytes: ByteArray,
        repoBaseUrl: String,
    ): List<AniyomiRepoEntry> {
        val base = AniyomiRepo.normalizeBase(repoBaseUrl)
        val decoded = MihonPbIndex.decode(bytes)
        val entries = ArrayList<AniyomiRepoEntry>(decoded.size)
        for (raw in decoded) {
            val entry = entryFromMap(raw, base)
            if (entry != null) entries.add(entry)
        }
        return entries
    }

    private fun entryFromJsonObject(raw: Any?, base: String): AniyomiRepoEntry? {
        val obj = raw as? JSONObject ?: return null
        val resources = obj.optJSONObject("resources")
        val apkUrl = str(resources?.opt("apkUrl"))
        val apk = apkUrl.substringBefore('?').substringAfterLast('/')
        val pkg = str(obj.opt("packageName"))
        if (pkg.isEmpty() || apk.isEmpty()) return null
        val iconUrl = str(resources?.opt("iconUrl"))

        val sources = ArrayList<AniyomiRepoSource>()
        val rawSources = obj.optJSONArray("sources")
        if (rawSources != null) {
            for (i in 0 until rawSources.length()) {
                val s = rawSources.optJSONObject(i) ?: continue
                sources.add(
                    AniyomiRepoSource(
                        id = str(s.opt("id")).toLongOrNull() ?: 0L,
                        lang = str(s.opt("language")),
                        name = str(s.opt("name")),
                        baseUrl = str(s.opt("homeUrl")),
                    ),
                )
            }
        }

        val distinctLangs = sources.map { it.lang }.filter { it.isNotEmpty() }.toSet()
        val lang = if (distinctLangs.size == 1) distinctLangs.first() else "all"

        return AniyomiRepoEntry(
            name = str(obj.opt("name")),
            pkg = pkg,
            apk = apk,
            lang = lang,
            version = str(obj.opt("versionName")),
            code = intVal(obj.opt("versionCode")),
            nsfw = str(obj.opt("contentWarning")) == "CONTENT_WARNING_NSFW",
            sources = sources,
            repoBaseUrl = base,
            absoluteApkUrl = apkUrl,
            absoluteIconUrl = iconUrl,
        )
    }

    private fun entryFromMap(raw: Map<String, Any?>, base: String): AniyomiRepoEntry? {
        val pkg = str(raw["packageName"])
        val resources = raw["resources"] as? Map<*, *>
        val apkUrl = str(resources?.get("apkUrl"))
        val apk = apkUrl.substringBefore('?').substringAfterLast('/')
        val iconUrl = str(resources?.get("iconUrl"))
        if (pkg.isEmpty() || apk.isEmpty()) return null

        val sources = ArrayList<AniyomiRepoSource>()
        val rawSources = raw["sources"] as? List<*>
        if (rawSources != null) {
            for (s in rawSources) {
                val m = s as? Map<*, *> ?: continue
                sources.add(
                    AniyomiRepoSource(
                        id = str(m["id"]).toLongOrNull() ?: 0L,
                        lang = str(m["language"]),
                        name = str(m["name"]),
                        baseUrl = str(m["homeUrl"]),
                    ),
                )
            }
        }

        val distinctLangs = sources.map { it.lang }.filter { it.isNotEmpty() }.toSet()
        val lang = if (distinctLangs.size == 1) distinctLangs.first() else "all"

        return AniyomiRepoEntry(
            name = str(raw["name"]),
            pkg = pkg,
            apk = apk,
            lang = lang,
            version = str(raw["versionName"]),
            code = intVal(raw["versionCode"]),
            nsfw = str(raw["contentWarning"]) == "CONTENT_WARNING_NSFW",
            sources = sources,
            repoBaseUrl = base,
            absoluteApkUrl = apkUrl,
            absoluteIconUrl = iconUrl,
        )
    }

    private fun str(v: Any?): String = when {
        v == null || v === JSONObject.NULL -> ""
        else -> v.toString()
    }

    private fun intVal(v: Any?): Int = when (v) {
        is Number -> v.toInt()
        else -> str(v).trim().toIntOrNull() ?: 0
    }

    suspend fun fetchIndex(
        repoBaseUrl: String,
        client: OkHttpClient? = null,
    ): List<AniyomiRepoEntry> = withContext(Dispatchers.IO) {
        val http = client ?: sl.getOrNull<OkHttpClient>() ?: OkHttpClient()
        val base = AniyomiRepo.normalizeBase(repoBaseUrl)
        var lastError: Any? = null

        for (file in INDEX_FILES) {
            val isPb = file.endsWith(".pb")
            val direct = "$base/$file"
            val urls = listOf(direct) + githubMirrors(direct)
            for (url in urls) {
                if (isPb) {
                    var bytes: ByteArray? = null
                    try {
                        val req = Request.Builder().url(url).get().build()
                        http.newCall(req).execute().use { resp ->
                            if (resp.code < 300) {
                                bytes = resp.body?.bytes()
                            }
                        }
                    } catch (e: Throwable) {
                        lastError = e
                        continue
                    }
                    val pbBytes = bytes
                    if (pbBytes == null || pbBytes.isEmpty()) continue
                    try {
                        val entries = parsePbIndex(pbBytes, repoBaseUrl = base)
                        SourceIconStore.recordAll(entries)
                        return@withContext entries
                    } catch (e: Throwable) {
                        lastError = e
                        break // Fall through to index.json.
                    }
                }

                var body: String? = null
                try {
                    val req = Request.Builder().url(url).get().build()
                    http.newCall(req).execute().use { resp ->
                        if (resp.code < 300) {
                            body = resp.body?.string()
                        }
                    }
                } catch (e: Throwable) {
                    lastError = e
                    continue
                }
                if (body.isNullOrBlank()) continue
                val entries = parseIndex(body!!, repoBaseUrl = base)
                SourceIconStore.recordAll(entries)
                return@withContext entries
            }
        }

        throw MihonRepoException(
            "couldn't read this repo's index — ${lastError ?: "no response"}",
        )
    }
}
