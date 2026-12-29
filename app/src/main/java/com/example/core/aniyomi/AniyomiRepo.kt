/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_repo.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import com.example.core.di.sl
import com.example.core.hive.SourceIconRepoEntry
import com.example.core.hive.SourceIconStore
import com.example.core.mihon.MihonRepo
import com.example.core.mihon.MihonRepoException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/** A single anime source entry within a repo index entry. */
data class AniyomiRepoSource(
    val id: Long,
    val lang: String,
    val name: String,
    val baseUrl: String,
) {
    companion object {
        fun fromJson(json: Map<String, Any?>): AniyomiRepoSource = AniyomiRepoSource(
            id = (json["id"] as Number).toLong(),
            lang = json["lang"] as? String ?: "",
            name = json["name"] as? String ?: "",
            baseUrl = json["baseUrl"] as? String ?: "",
        )
    }
}

/**
 * One extension entry from an Aniyomi/Mihon repository index.
 */
data class AniyomiRepoEntry(
    val name: String,
    override val pkg: String,
    val apk: String,
    val lang: String,
    val version: String,
    val code: Int,
    /** Whether the extension is marked NSFW. */
    val nsfw: Boolean,
    val sources: List<AniyomiRepoSource>,
    val repoBaseUrl: String,
    val absoluteApkUrl: String = "",
    val absoluteIconUrl: String = "",
) : SourceIconRepoEntry {

    val apkUrl: String = if (absoluteApkUrl.startsWith("http")) {
        absoluteApkUrl
    } else {
        "${AniyomiRepo.normalizeBase(repoBaseUrl)}/apk/$apk"
    }

    override val iconUrl: String = if (absoluteIconUrl.startsWith("http")) {
        absoluteIconUrl
    } else {
        "${AniyomiRepo.normalizeBase(repoBaseUrl)}/icon/$pkg.png"
    }
}

/** Utilities for reading Aniyomi extension repository index files. */
object AniyomiRepo {
    private val INDEX_FILES = listOf(
        "index.pb",
        "index.json",
        "index.min.json",
    )

    private val STRIP_SUFFIXES = listOf(
        "/index.min.json",
        "/index.json",
        "/index.pb",
    )

    /** Normalises a repo base URL to the directory holding index files and APKs. */
    fun normalizeBase(base: String): String {
        var b = base.trim()
        while (b.endsWith('/')) {
            b = b.substring(0, b.length - 1)
        }
        for (suffix in STRIP_SUFFIXES) {
            if (b.endsWith(suffix)) {
                b = b.substring(0, b.length - suffix.length)
                break
            }
        }
        while (b.endsWith('/')) {
            b = b.substring(0, b.length - 1)
        }
        return b
    }

    /**
     * Parses a legacy `index.min.json` JSON array string into [AniyomiRepoEntry]s.
     * Malformed entries are skipped; invalid JSON returns an empty list. Never throws.
     */
    fun parseIndex(
        json: String,
        repoBaseUrl: String,
    ): List<AniyomiRepoEntry> {
        val entries = ArrayList<AniyomiRepoEntry>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                try {
                    val m = arr.optJSONObject(i) ?: continue
                    val rawSources = m.optJSONArray("sources")
                    val sources = ArrayList<AniyomiRepoSource>()
                    if (rawSources != null) {
                        for (j in 0 until rawSources.length()) {
                            try {
                                val s = rawSources.optJSONObject(j) ?: continue
                                sources.add(
                                    AniyomiRepoSource(
                                        id = s.getLong("id"),
                                        lang = s.optString("lang", ""),
                                        name = s.optString("name", ""),
                                        baseUrl = s.optString("baseUrl", ""),
                                    ),
                                )
                            } catch (_: Throwable) {
                                // Skip malformed source entry.
                            }
                        }
                    }
                    entries.add(
                        AniyomiRepoEntry(
                            name = m.optString("name", ""),
                            pkg = m.optString("pkg", ""),
                            apk = m.optString("apk", ""),
                            lang = m.optString("lang", ""),
                            version = m.optString("version", ""),
                            code = m.optInt("code", 0),
                            nsfw = m.optInt("nsfw", 0) != 0,
                            sources = sources,
                            repoBaseUrl = repoBaseUrl,
                        ),
                    )
                } catch (_: Throwable) {
                    // Skip malformed entry.
                }
            }
        } catch (_: Throwable) {
            // Invalid JSON — return empty.
        }
        return entries
    }

    private fun jsDelivrUrl(url: String): String? {
        val uri = url.toHttpUrlOrNull() ?: return null
        if (uri.host != "raw.githubusercontent.com") return null
        val segs = uri.pathSegments.filter { it.isNotEmpty() }
        if (segs.size < 3) return null
        val owner = segs[0]
        val repo = segs[1]
        val branch = segs[2]
        val tail = segs.drop(3).joinToString("/")
        return "https://gcore.jsdelivr.net/gh/$owner/$repo@$branch/$tail"
    }

    /**
     * Fetches and parses the index for [repoBaseUrl], walking `index.pb` ->
     * `index.json` -> `index.min.json`, each direct then jsDelivr mirror.
     */
    suspend fun fetchIndex(
        repoBaseUrl: String,
        client: OkHttpClient? = null,
    ): List<AniyomiRepoEntry> = withContext(Dispatchers.IO) {
        val http = client ?: sl.getOrNull<OkHttpClient>() ?: OkHttpClient()
        val base = normalizeBase(repoBaseUrl)
        var lastError: Any? = null

        for (file in INDEX_FILES) {
            val isPb = file.endsWith(".pb")
            val direct = "$base/$file"
            val mirror = jsDelivrUrl(direct)
            val urls = buildList {
                add(direct)
                if (mirror != null) add(mirror)
            }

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
                        val entries = MihonRepo.parsePbIndex(pbBytes, repoBaseUrl = base)
                        if (entries.isEmpty()) {
                            lastError = "index.pb held no extensions"
                            break
                        }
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

                val entries = MihonRepo.parseIndex(body!!, repoBaseUrl = base)
                SourceIconStore.recordAll(entries)
                return@withContext entries
            }
        }

        throw MihonRepoException(
            "couldn't read this repo's index — ${lastError ?: "no response"}",
        )
    }
}
