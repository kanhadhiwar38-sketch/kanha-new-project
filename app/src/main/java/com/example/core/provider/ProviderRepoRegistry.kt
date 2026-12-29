/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/provider_repo_registry.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import android.util.Log
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

private const val TAG = "ProviderRepoRegistry"

/**
 * Bridge for `ProfileSources` until `lib/core/profiles/profile_sources.dart` lands.
 */
interface ProviderRepoProfilesBridge {
    fun isVisible(namespace: String, id: String): Boolean
    suspend fun addOwner(namespace: String, id: String, alreadyOnDevice: Boolean)
    suspend fun removeOwner(namespace: String, id: String): Boolean

    companion object {
        const val NS_REPO = "repo"
    }
}

/** A single source entry inside a provider repo manifest. */
data class RepoSource(
    val id: String,
    val name: String,
    val version: String,
    /** `"anime"` or `"movie"`. */
    val type: String,
    val lang: String,
    /** Relative path to the `.js` file or an absolute `http(s)` URL. */
    val file: String,
    val logo: String? = null,
    val nsfw: Boolean = false,
) {
    fun toJson(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "id" to id,
        "name" to name,
        "version" to version,
        "type" to type,
        "lang" to lang,
        "file" to file,
    ).apply {
        if (logo != null) put("logo", logo)
        if (nsfw) put("nsfw", true)
    }

    companion object {
        fun fromJson(j: Map<*, *>): RepoSource = RepoSource(
            id = (j["id"] as String).trim(),
            name = (j["name"] as String).trim(),
            version = (j["version"] as? String) ?: "1.0.0",
            type = (j["type"] as? String) ?: "anime",
            lang = (j["lang"] as? String) ?: "en",
            file = (j["file"] as String).trim(),
            logo = j["logo"] as? String,
            nsfw = (j["nsfw"] as? Boolean) ?: false,
        )

        fun fromJsonObject(j: JSONObject): RepoSource = RepoSource(
            id = j.getString("id").trim(),
            name = j.getString("name").trim(),
            version = if (j.isNull("version")) "1.0.0" else j.optString("version", "1.0.0"),
            type = if (j.isNull("type")) "anime" else j.optString("type", "anime"),
            lang = if (j.isNull("lang")) "en" else j.optString("lang", "en"),
            file = j.getString("file").trim(),
            logo = if (j.isNull("logo")) null else j.optString("logo"),
            nsfw = j.optBoolean("nsfw", false),
        )
    }
}

/** One tracked provider repo and its cached manifest. */
data class ProviderRepo(
    val url: String,
    val name: String,
    val description: String,
    val sources: List<RepoSource>,
    val lastSyncedAtMs: Long,
    val customName: String? = null,
) {
    /** Display override wins over the manifest's own name. */
    val displayName: String
        get() {
            val c = customName?.trim()
            return if (!c.isNullOrEmpty()) c else name
        }

    fun toJson(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "url" to url,
        "name" to name,
        "description" to description,
        "sources" to sources.map { it.toJson() },
        "lastSyncedAt" to ProviderIsoTime.format(lastSyncedAtMs),
    ).apply {
        if (customName != null) put("customName", customName)
    }

    companion object {
        fun fromJson(j: Map<*, *>): ProviderRepo {
            val rawSources = j["sources"] as? List<*> ?: emptyList<Any>()
            val parsedSources = rawSources
                .mapNotNull { it as? Map<*, *> }
                .map { RepoSource.fromJson(it) }
            val rawCustom = (j["customName"] as? String)?.trim()
            return ProviderRepo(
                url = j["url"] as String,
                name = (j["name"] as? String) ?: "Unnamed repo",
                description = (j["description"] as? String) ?: "",
                sources = parsedSources,
                lastSyncedAtMs = ProviderIsoTime.parseOrEpoch(j["lastSyncedAt"] as? String),
                customName = rawCustom?.takeIf { it.isNotEmpty() },
            )
        }
    }
}

class ProviderRepoException(override val message: String) : Exception(message) {
    override fun toString(): String = "ProviderRepoException: $message"
}

data class ProviderRepoEvent(
    val url: String,
    val deleted: Boolean,
)

/**
 * Local registry of provider repos (CloudStream-style discovery).
 */
class ProviderReposRegistry(
    private val httpClient: OkHttpClient,
    private val profiles: ProviderRepoProfilesBridge? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val events = MutableSharedFlow<ProviderRepoEvent>(extraBufferCapacity = 32)

    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    /** Repos the active profile has added. */
    fun getAll(): List<ProviderRepo> {
        val p = profiles ?: return getAllRaw()
        return getAllRaw().filter { p.isVisible(ProviderRepoProfilesBridge.NS_REPO, it.url) }
    }

    /** Every repo on the device, sorted most-recently-synced first. */
    fun getAllRaw(): List<ProviderRepo> {
        val out = ArrayList<ProviderRepo>()
        for (raw in box.values) {
            if (raw !is Map<*, *>) continue
            try {
                out.add(ProviderRepo.fromJson(raw))
            } catch (e: Throwable) {
                Log.w(TAG, "ProviderReposRegistry.getAll: corrupt entry — ${e.message}")
            }
        }
        out.sortByDescending { it.lastSyncedAtMs }
        return out
    }

    fun get(url: String): ProviderRepo? {
        val raw = box[url] as? Map<*, *> ?: return null
        return try {
            ProviderRepo.fromJson(raw)
        } catch (_: Throwable) {
            null
        }
    }

    fun has(url: String): Boolean = box.containsKey(url)

    /**
     * Fetches the manifest at [url], parses it, and persists it.
     * Existing `customName` is preserved across refreshes.
     */
    suspend fun fetchAndCache(
        url: String,
        customName: String? = null,
        claim: Boolean = true,
    ): ProviderRepo = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            throw ProviderRepoException("Repo URL is empty")
        }
        val existing = get(trimmed)
        val resolvedCustomName = customName?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.customName
        try {
            val sep = if (trimmed.contains('?')) '&' else '?'
            val fetchUrl = "$trimmed${sep}_=${clockMs()}"
            val req = Request.Builder()
                .url(fetchUrl)
                .header("Cache-Control", "no-cache")
                .build()
            val body = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw ProviderRepoException("HTTP ${resp.code}: ${resp.message}")
                }
                resp.body?.string()
            }
            if (body.isNullOrEmpty()) {
                throw ProviderRepoException("Empty manifest response")
            }
            val json = JSONObject(body)
            val sourcesArr = json.optJSONArray("sources")
            val parsedSources = ArrayList<RepoSource>()
            if (sourcesArr != null) {
                for (i in 0 until sourcesArr.length()) {
                    val obj = sourcesArr.optJSONObject(i) ?: continue
                    parsedSources.add(RepoSource.fromJsonObject(obj))
                }
            }
            val repo = ProviderRepo(
                url = trimmed,
                name = if (json.isNull("name")) "Unnamed repo" else json.optString("name", "Unnamed repo"),
                description = if (json.isNull("description")) "" else json.optString("description", ""),
                sources = parsedSources,
                lastSyncedAtMs = clockMs(),
                customName = resolvedCustomName,
            )
            val wasThere = box.containsKey(trimmed)
            box.put(trimmed, repo.toJson())
            events.tryEmit(ProviderRepoEvent(url = trimmed, deleted = false))
            if (claim) {
                profiles?.addOwner(ProviderRepoProfilesBridge.NS_REPO, trimmed, alreadyOnDevice = wasThere)
            }
            repo
        } catch (e: ProviderRepoException) {
            throw e
        } catch (e: IOException) {
            throw ProviderRepoException("HTTP ?: ${e.message ?: e}")
        } catch (e: JSONException) {
            throw ProviderRepoException("Manifest is not valid JSON: ${e.message}")
        }
    }

    /**
     * Removes a repo from the registry (already-installed sources stay intact).
     * With profiles, only deletes when no profile still owns it.
     */
    suspend fun remove(url: String) {
        val p = profiles
        if (p != null && !p.removeOwner(ProviderRepoProfilesBridge.NS_REPO, url)) return
        box.delete(url)
        events.tryEmit(ProviderRepoEvent(url = url, deleted = true))
    }

    /** Sets (or clears if blank) the user's local display-name override for [url]. */
    suspend fun setCustomName(url: String, name: String?) {
        val existing = get(url) ?: return
        val resolved = name?.trim()?.takeIf { it.isNotEmpty() }
        val updated = existing.copy(customName = resolved)
        box.put(url, updated.toJson())
        events.tryEmit(ProviderRepoEvent(url = url, deleted = false))
    }

    /** Resolves a [RepoSource]'s relative `file` against the manifest's directory. */
    fun resolveFileUrl(repo: ProviderRepo, source: RepoSource): String =
        joinAgainstManifest(repo.url, source.file)

    fun watch(): SharedFlow<ProviderRepoEvent> = events.asSharedFlow()

    companion object {
        const val BOX_NAME = "provider_repos"

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }

        /** Resolves a source's optional `logo` against the manifest's directory. */
        fun resolveLogoUrl(repo: ProviderRepo, source: RepoSource): String? {
            val logo = source.logo
            if (logo.isNullOrEmpty()) return null
            return joinAgainstManifest(repo.url, logo)
        }

        private fun joinAgainstManifest(manifestUrl: String, relOrAbs: String): String {
            if (relOrAbs.startsWith("http://") || relOrAbs.startsWith("https://")) {
                return relOrAbs
            }
            val parsed = manifestUrl.toHttpUrlOrNull() ?: return relOrAbs
            val segs = parsed.pathSegments.toMutableList()
            if (segs.isNotEmpty()) segs.removeAt(segs.lastIndex)
            val dir = if (segs.isEmpty()) "" else "${segs.joinToString("/")}/"
            return parsed.newBuilder()
                .encodedPath("/$dir$relOrAbs")
                .build()
                .toString()
        }
    }
}
