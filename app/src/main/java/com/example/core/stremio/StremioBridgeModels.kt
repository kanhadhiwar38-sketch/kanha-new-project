/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Native Kotlin implementation of `zangetsu_source_bridge/stremio` protocol types
 * for: lib/core/stremio/
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.debrid.TorboxStreamInfoRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

class StremioFailure(
    override val message: String,
) : Exception(message)

enum class StremioStreamKind {
    DIRECT,
    TORRENT,
    YOUTUBE,
}

data class StremioSubtitle(
    val url: String,
    val lang: String,
    val format: String? = null,
)

data class StremioStream(
    val kind: StremioStreamKind,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIndex: Int? = null,
    val trackers: List<String> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
    override val name: String? = null,
    override val description: String? = null,
    override val fileName: String? = null,
    val videoHash: String? = null,
    override val videoSize: Long? = null,
    val bingeGroup: String? = null,
    val ytId: String? = null,
    val subtitles: List<StremioSubtitle> = emptyList(),
) : TorboxStreamInfoRef {
    val isPlayable: Boolean
        get() = when (kind) {
            StremioStreamKind.DIRECT -> !url.isNullOrBlank()
            StremioStreamKind.TORRENT -> !infoHash.isNullOrBlank()
            StremioStreamKind.YOUTUBE -> !ytId.isNullOrBlank()
        }
}

data class StremioExtra(
    val name: String,
    val isRequired: Boolean = false,
    val options: List<String> = emptyList(),
)

data class StremioCatalog(
    val type: String,
    val id: String,
    val name: String,
    val extras: List<StremioExtra> = emptyList(),
) {
    val isSearchable: Boolean
        get() = extras.any { it.name == "search" }

    val isPaged: Boolean
        get() = extras.any { it.name == "skip" }
}

data class StremioResourceDescriptor(
    val name: String,
    val types: List<String> = emptyList(),
    val idPrefixes: List<String> = emptyList(),
) {
    fun acceptsType(type: String): Boolean =
        types.isEmpty() || types.contains(type)

    fun acceptsId(itemId: String): Boolean =
        idPrefixes.isEmpty() || idPrefixes.any { itemId.startsWith(it) }
}

data class StremioManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String? = null,
    val logo: String? = null,
    val types: List<String> = emptyList(),
    val idPrefixes: List<String> = emptyList(),
    val resources: List<StremioResourceDescriptor> = emptyList(),
    val catalogs: List<StremioCatalog> = emptyList(),
    val configurationUrl: URI? = null,
    val configurable: Boolean = false,
)

data class StremioMetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val posterShape: String? = null,
    val landscapePoster: String? = null,
)

data class StremioCatalogPage(
    val metas: List<StremioMetaPreview> = emptyList(),
)

data class StremioVideo(
    val id: String,
    val title: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val released: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
)

data class StremioMeta(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val releaseInfo: String? = null,
    val videos: List<StremioVideo> = emptyList(),
    val defaultVideoId: String? = null,
    val hasScheduledVideos: Boolean = false,
    val externalIds: Map<String, String> = emptyMap(),
) {
    fun externalId(key: String): String? = externalIds[key]
}

class StremioClient(
    private val allowHttp: Boolean = false,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build(),
) {
    private fun validateBase(base: URI) {
        val scheme = base.scheme?.lowercase(Locale.ROOT)
        if (scheme != "https" && !(allowHttp && scheme == "http")) {
            throw StremioFailure("Addon URL requires HTTPS")
        }
        if (base.host.isNullOrBlank()) {
            throw StremioFailure("Invalid addon host")
        }
    }

    private fun buildEndpoint(base: URI, suffix: String): String {
        validateBase(base)
        val raw = base.toString().trimEnd('/')
        val cleanSuffix = suffix.trimStart('/')
        return "$raw/$cleanSuffix"
    }

    private fun encodeSeg(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private suspend fun getJson(url: String): JSONObject = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw StremioFailure("HTTP ${resp.code}")
                }
                val body = resp.body?.string()
                    ?: throw StremioFailure("Empty response")
                if (body.toByteArray(Charsets.UTF_8).size > MAX_RESPONSE_BYTES) {
                    throw StremioFailure("Addon response is too large")
                }
                val decoded = JSONTokener(body).nextValue() as? JSONObject
                    ?: throw StremioFailure("Invalid addon JSON response")
                decoded
            }
        } catch (e: StremioFailure) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            throw StremioFailure(t.message ?: "Addon request failed")
        }
    }

    suspend fun manifest(base: URI): StremioManifest {
        val obj = getJson(buildEndpoint(base, "manifest.json"))
        val behaviorHints = obj.optJSONObject("behaviorHints")
        val configurable = behaviorHints?.optBoolean("configurable", false) == true ||
            obj.optBoolean("configurable", false)
        val configUrl = behaviorHints?.optString("configurationURL")?.ifBlank { null }
            ?.let { runCatching { URI(it) }.getOrNull() }
            ?: run {
                val baseRaw = base.toString().trimEnd('/')
                if (configurable) runCatching { URI("$baseRaw/configure") }.getOrNull() else null
            }

        return StremioManifest(
            id = obj.optString("id", "").ifBlank { throw StremioFailure("Manifest missing id") },
            name = obj.optString("name", "").ifBlank { throw StremioFailure("Manifest missing name") },
            version = obj.optString("version", "0.0.0"),
            description = obj.optString("description").ifBlank { null },
            logo = obj.optString("logo").ifBlank { null },
            types = obj.optJSONArray("types").toStringList(),
            idPrefixes = obj.optJSONArray("idPrefixes").toStringList(),
            resources = parseResources(obj.optJSONArray("resources")),
            catalogs = parseCatalogs(obj.optJSONArray("catalogs")),
            configurationUrl = configUrl,
            configurable = configurable,
        )
    }

    suspend fun catalog(
        base: URI,
        type: String,
        catalogId: String,
        search: String? = null,
        skip: Int? = null,
        genre: String? = null,
    ): StremioCatalogPage {
        val extras = buildList {
            if (!search.isNullOrBlank()) add("search=${encodeSeg(search)}")
            if (!genre.isNullOrBlank()) add("genre=${encodeSeg(genre)}")
            if (skip != null && skip > 0) add("skip=$skip")
        }
        val extraSeg = if (extras.isEmpty()) "" else "/${extras.joinToString("&")}"
        val endpoint = buildEndpoint(base, "catalog/${encodeSeg(type)}/${encodeSeg(catalogId)}$extraSeg.json")
        val obj = getJson(endpoint)
        val arr = obj.optJSONArray("metas") ?: return StremioCatalogPage()
        val metas = ArrayList<StremioMetaPreview>(arr.length())
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("id").ifBlank { continue }
            val name = m.optString("name").ifBlank { continue }
            metas.add(
                StremioMetaPreview(
                    id = id,
                    type = m.optString("type").ifBlank { type },
                    name = name,
                    poster = m.optString("poster").ifBlank { null },
                    background = m.optString("background").ifBlank { null },
                    logo = m.optString("logo").ifBlank { null },
                    posterShape = m.optString("posterShape").ifBlank { null },
                    landscapePoster = m.optString("landscapePoster").ifBlank { null },
                ),
            )
        }
        return StremioCatalogPage(metas = metas)
    }

    suspend fun meta(
        base: URI,
        type: String,
        id: String,
    ): StremioMeta? {
        val endpoint = buildEndpoint(base, "meta/${encodeSeg(type)}/${encodeSeg(id)}.json")
        val obj = getJson(endpoint)
        val m = obj.optJSONObject("meta") ?: return null
        val metaId = m.optString("id").ifBlank { id }
        val metaType = m.optString("type").ifBlank { type }
        val name = m.optString("name").ifBlank { return null }

        val externalIds = LinkedHashMap<String, String>()
        m.optString("imdb_id").ifBlank { null }?.let { externalIds["imdb"] = it }
        if (metaId.startsWith("tt")) externalIds.putIfAbsent("imdb", metaId)
        m.opt("moviedb_id")?.toString()?.toIntOrNull()?.let { externalIds["tmdb"] = it.toString() }
        m.optJSONObject("behaviorHints")?.optString("defaultVideoId")?.ifBlank { null }?.let {
            // handled below
        }
        val links = m.optJSONArray("links")
        if (links != null) {
            for (i in 0 until links.length()) {
                val link = links.optJSONObject(i) ?: continue
                val url = link.optString("url")
                if (url.contains("imdb.com/title/tt")) {
                    val tt = url.substringAfter("imdb.com/title/").substringBefore('/')
                    if (tt.startsWith("tt")) externalIds.putIfAbsent("imdb", tt)
                }
            }
        }
        if (metaId.startsWith("tmdb:")) {
            externalIds.putIfAbsent("tmdb", metaId.removePrefix("tmdb:"))
        }
        if (metaId.startsWith("mal:")) {
            externalIds.putIfAbsent("mal", metaId.removePrefix("mal:"))
        }
        if (metaId.startsWith("kitsu:")) {
            externalIds.putIfAbsent("kitsu", metaId.removePrefix("kitsu:"))
        }

        val videosArr = m.optJSONArray("videos")
        val videos = ArrayList<StremioVideo>(videosArr?.length() ?: 0)
        if (videosArr != null) {
            for (i in 0 until videosArr.length()) {
                val v = videosArr.optJSONObject(i) ?: continue
                val vid = v.optString("id").ifBlank { continue }
                videos.add(
                    StremioVideo(
                        id = vid,
                        title = v.optString("title").ifBlank { v.optString("name").ifBlank { null } },
                        season = if (v.has("season") && !v.isNull("season")) v.optInt("season") else null,
                        episode = if (v.has("episode") && !v.isNull("episode")) v.optInt("episode") else null,
                        released = v.optString("released").ifBlank { null },
                        thumbnail = v.optString("thumbnail").ifBlank { null },
                        overview = v.optString("overview").ifBlank { null },
                    ),
                )
            }
        }

        val bh = m.optJSONObject("behaviorHints")
        return StremioMeta(
            id = metaId,
            type = metaType,
            name = name,
            poster = m.optString("poster").ifBlank { null },
            background = m.optString("background").ifBlank { null },
            logo = m.optString("logo").ifBlank { null },
            description = m.optString("description").ifBlank { null },
            genres = m.optJSONArray("genres").toStringList()
                .ifEmpty { m.optJSONArray("genre").toStringList() },
            releaseInfo = m.optString("releaseInfo").ifBlank { null },
            videos = videos,
            defaultVideoId = bh?.optString("defaultVideoId")?.ifBlank { null },
            hasScheduledVideos = bh?.optBoolean("hasScheduledVideos", false) == true,
            externalIds = externalIds,
        )
    }

    suspend fun streams(
        base: URI,
        type: String,
        id: String,
    ): List<StremioStream> {
        val endpoint = buildEndpoint(base, "stream/${encodeSeg(type)}/${encodeSeg(id)}.json")
        val obj = getJson(endpoint)
        val arr = obj.optJSONArray("streams") ?: return emptyList()
        val out = ArrayList<StremioStream>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            parseStream(s)?.let(out::add)
        }
        return out
    }

    suspend fun subtitles(
        base: URI,
        type: String,
        id: String,
        filename: String? = null,
        videoHash: String? = null,
        videoSize: Long? = null,
    ): List<StremioSubtitle> {
        val extras = buildList {
            if (!videoHash.isNullOrBlank()) add("videoHash=${encodeSeg(videoHash)}")
            if (videoSize != null && videoSize > 0) add("videoSize=$videoSize")
            if (!filename.isNullOrBlank()) add("filename=${encodeSeg(filename)}")
        }
        val extraSeg = if (extras.isEmpty()) "" else "/${extras.joinToString("&")}"
        val endpoint = buildEndpoint(base, "subtitles/${encodeSeg(type)}/${encodeSeg(id)}$extraSeg.json")
        val obj = getJson(endpoint)
        val arr = obj.optJSONArray("subtitles") ?: return emptyList()
        val out = ArrayList<StremioSubtitle>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val url = s.optString("url").ifBlank { continue }
            val lang = s.optString("lang").ifBlank { continue }
            out.add(
                StremioSubtitle(
                    url = url,
                    lang = lang,
                    format = s.optString("format").ifBlank { null },
                ),
            )
        }
        return out
    }

    private fun parseStream(s: JSONObject): StremioStream? {
        val url = s.optString("url").ifBlank { null }
        val infoHash = s.optString("infoHash").ifBlank { null }
        val ytId = s.optString("ytId").ifBlank { null }
        val kind = when {
            !ytId.isNullOrBlank() -> StremioStreamKind.YOUTUBE
            !infoHash.isNullOrBlank() -> StremioStreamKind.TORRENT
            !url.isNullOrBlank() -> StremioStreamKind.DIRECT
            else -> return null
        }

        val bh = s.optJSONObject("behaviorHints")
        val proxyHeaders = bh?.optJSONObject("proxyHeaders")?.optJSONObject("request")
        val headers = LinkedHashMap<String, String>()
        if (proxyHeaders != null) {
            val keys = proxyHeaders.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = proxyHeaders.opt(k)
                if (v is String && v.isNotBlank()) headers[k] = v
            }
        }

        val trackers = ArrayList<String>()
        val sourcesArr = s.optJSONArray("sources")
        if (sourcesArr != null) {
            for (i in 0 until sourcesArr.length()) {
                val src = sourcesArr.optString(i)
                if (src.startsWith("tracker:")) {
                    trackers.add(src.removePrefix("tracker:"))
                }
            }
        }

        val subsArr = s.optJSONArray("subtitles")
        val subs = ArrayList<StremioSubtitle>()
        if (subsArr != null) {
            for (i in 0 until subsArr.length()) {
                val sub = subsArr.optJSONObject(i) ?: continue
                val subUrl = sub.optString("url").ifBlank { continue }
                val lang = sub.optString("lang").ifBlank { "und" }
                subs.add(
                    StremioSubtitle(
                        url = subUrl,
                        lang = lang,
                        format = sub.optString("format").ifBlank { null },
                    ),
                )
            }
        }

        val fileIdx = if (s.has("fileIdx") && !s.isNull("fileIdx")) s.optInt("fileIdx") else null
        val videoSize = bh?.optLong("videoSize", -1L)?.takeIf { it > 0L }

        return StremioStream(
            kind = kind,
            url = url,
            infoHash = infoHash,
            fileIndex = fileIdx,
            trackers = trackers,
            headers = headers,
            name = s.optString("name").ifBlank { s.optString("title").ifBlank { null } },
            description = s.optString("description").ifBlank { null },
            fileName = bh?.optString("filename")?.ifBlank { null },
            videoHash = bh?.optString("videoHash")?.ifBlank { null },
            videoSize = videoSize,
            bingeGroup = bh?.optString("bingeGroup")?.ifBlank { null },
            ytId = ytId,
            subtitles = subs,
        )
    }

    private fun parseResources(arr: JSONArray?): List<StremioResourceDescriptor> {
        if (arr == null) return emptyList()
        val out = ArrayList<StremioResourceDescriptor>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            when (item) {
                is String -> out.add(StremioResourceDescriptor(name = item))
                is JSONObject -> {
                    val name = item.optString("name").ifBlank { continue }
                    out.add(
                        StremioResourceDescriptor(
                            name = name,
                            types = item.optJSONArray("types").toStringList(),
                            idPrefixes = item.optJSONArray("idPrefixes").toStringList(),
                        ),
                    )
                }
            }
        }
        return out
    }

    private fun parseCatalogs(arr: JSONArray?): List<StremioCatalog> {
        if (arr == null) return emptyList()
        val out = ArrayList<StremioCatalog>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val type = c.optString("type").ifBlank { continue }
            val id = c.optString("id").ifBlank { continue }
            val name = c.optString("name").ifBlank { id }
            val extrasArr = c.optJSONArray("extra") ?: c.optJSONArray("extras")
            val extras = ArrayList<StremioExtra>(extrasArr?.length() ?: 0)
            if (extrasArr != null) {
                for (j in 0 until extrasArr.length()) {
                    val e = extrasArr.optJSONObject(j) ?: continue
                    val ename = e.optString("name").ifBlank { continue }
                    extras.add(
                        StremioExtra(
                            name = ename,
                            isRequired = e.optBoolean("isRequired", false),
                            options = e.optJSONArray("options").toStringList(),
                        ),
                    )
                }
            }
            if (extrasArr == null) {
                val extraSupported = c.optJSONArray("extraSupported").toStringList()
                val extraRequired = c.optJSONArray("extraRequired").toStringList()
                for (ename in extraSupported) {
                    extras.add(
                        StremioExtra(
                            name = ename,
                            isRequired = ename in extraRequired,
                        ),
                    )
                }
            }
            out.add(StremioCatalog(type = type, id = id, name = name, extras = extras))
        }
        return out
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            val s = opt(i) as? String ?: continue
            out.add(s)
        }
        return out
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    }
}
