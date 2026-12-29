/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/anilist/anilist_api.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.anilist

import com.example.core.metadata.EnrichmentAniListGateway
import com.example.core.metadata.EnrichmentAniListMedia
import com.example.core.metadata.EnrichmentExtras
import com.example.core.models.CastMember
import com.example.core.models.MediaRelation
import com.example.core.models.PersonRef
import com.example.core.models.PersonSource
import com.example.core.tracker.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private fun aniListMediaType(kind: MediaKind): String =
    if (kind == MediaKind.MANGA) "MANGA" else "ANIME"

private fun aniListTotalCountFields(kind: MediaKind): String =
    if (kind == MediaKind.MANGA) "chapters volumes" else "episodes"

fun mediaByMalIdQuery(kind: MediaKind): String =
    "query(\$idMal:Int){ Media(idMal:\$idMal, type:${aniListMediaType(kind)}){ " +
        "id ${aniListTotalCountFields(kind)} } }"

fun mediaBySearchQuery(kind: MediaKind): String =
    "query(\$search:String){ Media(search:\$search, type:${aniListMediaType(kind)}){ " +
        "id ${aniListTotalCountFields(kind)} } }"

fun mediaEntryQuery(kind: MediaKind): String =
    "query(\$id:Int){ Media(id:\$id){ ${aniListTotalCountFields(kind)} " +
        "title{ romaji english native } " +
        "nextAiringEpisode{ episode airingAt } " +
        "mediaListEntry{ status score(format:POINT_10) progress private } } }"

fun searchMediaQuery(kind: MediaKind, novelFormat: Boolean = false): String {
    val formatArg = if (kind == MediaKind.MANGA && novelFormat) ",format_in:[NOVEL]" else ""
    return "query(\$q:String,\$n:Int){ Page(perPage:\$n){ media(search:\$q,type:${aniListMediaType(kind)}$formatArg){ " +
        "id idMal ${aniListTotalCountFields(kind)} format seasonYear " +
        "title{ romaji english native } coverImage{ large } } } }"
}

fun mediaListCollectionQuery(kind: MediaKind): String {
    val formatField = if (kind == MediaKind.MANGA) " format" else ""
    val airingField = if (kind == MediaKind.MANGA) "" else " nextAiringEpisode{episode}"
    return "query(\$u:String){ MediaListCollection(userName:\$u, type:${aniListMediaType(kind)}){ " +
        "lists { status entries { status progress score(format:POINT_10) " +
        "updatedAt private customLists(asArray:true) " +
        "media { id idMal title { romaji english native }$formatField " +
        "${aniListTotalCountFields(kind)}$airingField status coverImage { large } } } } } }"
}

private fun parseViewerTitleLanguage(raw: String?): TitleLanguage? = when (raw) {
    "ROMAJI", "ROMAJI_STYLISED" -> TitleLanguage.ROMAJI
    "ENGLISH", "ENGLISH_STYLISED" -> TitleLanguage.ENGLISH
    "NATIVE", "NATIVE_STYLISED" -> TitleLanguage.NATIVE
    else -> null
}

/** The signed-in AniList user. */
data class AniListViewer(
    val id: Int,
    val name: String,
    val avatar: String? = null,
    val titleLanguage: TitleLanguage? = null,
)

data class AniListMediaMatch(
    val id: Int,
    val episodes: Int? = null,
)

data class AniListSeasonNeighbour(
    val relation: String,
    val id: Int,
    val idMal: Int?,
    val format: String?,
    val title: String,
    val cover: String?,
    val episodes: Int?,
)

/**
 * Thin AniList GraphQL client (`https://graphql.anilist.co`).
 */
class AniListApi(
    private val client: OkHttpClient,
    private val tokenProvider: () -> String? = { null },
) {
    private suspend fun gql(
        query: String,
        variables: Map<String, Any?>,
        auth: Boolean = false,
    ): Map<String, Any?>? {
        val tok = tokenProvider()
        if (auth && tok.isNullOrEmpty()) return null

        val payload = JSONObject().apply {
            put("query", query)
            put("variables", toJsonObject(variables))
        }.toString()

        val reqBuilder = Request.Builder()
            .url(AniListGraphql.ENDPOINT)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
        for ((k, v) in AniListGraphql.headers) {
            reqBuilder.header(k, v)
        }
        if (!tok.isNullOrEmpty()) {
            reqBuilder.header("Authorization", "Bearer $tok")
        }

        return withContext(Dispatchers.IO) {
            try {
                client.newCall(reqBuilder.build()).execute().use { res ->
                    if (res.code >= 500) return@use null
                    val bodyStr = res.body?.string().orEmpty()
                    if (bodyStr.isEmpty()) return@use null
                    val root = jsonObjectToMap(JSONObject(bodyStr))
                    @Suppress("UNCHECKED_CAST")
                    root["data"] as? Map<String, Any?>
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }
    }

    suspend fun customListNames(kind: MediaKind): List<String> {
        val field = if (kind == MediaKind.MANGA) "mangaList" else "animeList"
        val d = gql(
            "query{ Viewer{ mediaListOptions{ $field{ customLists } } } }",
            emptyMap(),
            auth = true,
        )
        val opts = (d?.get("Viewer") as? Map<*, *>)?.get("mediaListOptions") as? Map<*, *>
        val list = opts?.get(field) as? Map<*, *>
        val names = list?.get("customLists") as? List<*> ?: return emptyList()
        return names.filterIsInstance<String>()
    }

    suspend fun addCustomList(kind: MediaKind, name: String): List<String>? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val existing = customListNames(kind)
        val probe = gql("query{ Viewer{ id } }", emptyMap(), auth = true)
        if (probe?.get("Viewer") !is Map<*, *>) return null
        if (existing.any { it.equals(trimmed, ignoreCase = true) }) {
            return existing
        }
        val next = existing + trimmed
        val field = if (kind == MediaKind.MANGA) "mangaListOptions" else "animeListOptions"
        val d = gql(
            "mutation(\$lists:[String]){ UpdateUser($field:{ customLists:\$lists }){ id } }",
            mapOf("lists" to next),
            auth = true,
        )
        return if (d?.get("UpdateUser") is Map<*, *>) next else null
    }

    suspend fun saveCustomLists(mediaId: Int, names: List<String>): Boolean {
        val d = gql(
            "mutation(\$mediaId:Int,\$lists:[String]){ SaveMediaListEntry(mediaId:\$mediaId, customLists:\$lists){ id } }",
            mapOf("mediaId" to mediaId, "lists" to names),
            auth = true,
        )
        return d?.get("SaveMediaListEntry") is Map<*, *>
    }

    suspend fun viewer(): AniListViewer? {
        val d = gql(
            "query{ Viewer{ id name avatar{ medium large } options{ titleLanguage } } }",
            emptyMap(),
            auth = true,
        )
        val v = d?.get("Viewer") as? Map<*, *> ?: return null
        val id = (v["id"] as? Number)?.toInt() ?: return null
        val av = v["avatar"] as? Map<*, *>
        val opts = v["options"] as? Map<*, *>
        return AniListViewer(
            id = id,
            name = "${v["name"]}",
            avatar = (av?.get("large") ?: av?.get("medium")) as? String,
            titleLanguage = parseViewerTitleLanguage(opts?.get("titleLanguage") as? String),
        )
    }

    suspend fun genresByMalIds(
        ids: List<Int>,
        kind: MediaKind = MediaKind.ANIME,
    ): Map<Int, List<String>> {
        if (ids.isEmpty()) return emptyMap()
        val type = if (kind == MediaKind.MANGA) "MANGA" else "ANIME"
        val d = gql(
            "query(\$ids:[Int]){Page(perPage:50){media(idMal_in:\$ids,type:$type){idMal genres}}}",
            mapOf("ids" to ids),
        )
        val list = (d?.get("Page") as? Map<*, *>)?.get("media") as? List<*> ?: return emptyMap()
        val out = LinkedHashMap<Int, List<String>>()
        for (m in list) {
            val map = m as? Map<*, *> ?: continue
            val malId = (map["idMal"] as? Number)?.toInt() ?: continue
            val genres = (map["genres"] as? List<*>)?.map { "$it" } ?: emptyList()
            out[malId] = genres
        }
        return out
    }

    suspend fun mediaByMalId(
        malId: Int,
        kind: MediaKind = MediaKind.ANIME,
    ): AniListMediaMatch? {
        val d = gql(mediaByMalIdQuery(kind), mapOf("idMal" to malId))
        val m = d?.get("Media") as? Map<*, *> ?: return null
        val id = (m["id"] as? Number)?.toInt() ?: return null
        val total = (if (kind == MediaKind.MANGA) m["chapters"] else m["episodes"]) as? Number
        return AniListMediaMatch(id = id, episodes = total?.toInt())
    }

    suspend fun mediaBySearch(
        search: String,
        kind: MediaKind = MediaKind.ANIME,
    ): AniListMediaMatch? {
        val d = gql(mediaBySearchQuery(kind), mapOf("search" to search))
        val m = d?.get("Media") as? Map<*, *> ?: return null
        val id = (m["id"] as? Number)?.toInt() ?: return null
        val total = (if (kind == MediaKind.MANGA) m["chapters"] else m["episodes"]) as? Number
        return AniListMediaMatch(id = id, episodes = total?.toInt())
    }

    suspend fun readingExtrasBySearch(search: String): EnrichmentExtras {
        suspend fun tryOne(q: String): EnrichmentExtras {
            val d = gql(
                "query(\$search:String){ Media(search:\$search,type:MANGA){ $READING_EXTRAS_SELECTION } }",
                mapOf("search" to q),
            )
            val media = d?.get("Media") as? Map<*, *> ?: return EnrichmentExtras()
            val base = parseExtras(media, keepTypes = setOf("MANGA", "ANIME"))
            return EnrichmentExtras(
                cast = base.cast + parseStaff(media),
                relations = base.relations,
            )
        }
        var r = tryOne(search)
        if (r.cast.isEmpty() && r.relations.isEmpty()) {
            val cleaned = cleanSearchTitle(search)
            if (cleaned.isNotEmpty() && cleaned != search) {
                r = tryOne(cleaned)
            }
        }
        return r
    }

    private fun parseStaff(media: Map<*, *>): List<CastMember> {
        val out = ArrayList<CastMember>()
        val edges = (media["staff"] as? Map<*, *>)?.get("edges") as? List<*> ?: return out
        for (e in edges) {
            val edge = e as? Map<*, *> ?: continue
            val node = edge["node"] as? Map<*, *> ?: continue
            val name = (node["name"] as? Map<*, *>)?.get("full") as? String
            if (name.isNullOrEmpty()) continue
            val img = (node["image"] as? Map<*, *>)?.get("medium") as? String
            val id = (node["id"] as? Number)?.toInt()
            out.add(
                CastMember(
                    name = name,
                    role = edge["role"] as? String,
                    photo = img,
                    person = id?.let {
                        PersonRef(
                            id = it,
                            source = PersonSource.ANILIST_STAFF,
                            name = name,
                            photo = img,
                        )
                    },
                ),
            )
        }
        return out
    }

    suspend fun seasonNeighbours(anilistId: Int): List<AniListSeasonNeighbour> {
        val d = gql(
            "query(\$id:Int){ Media(id:\$id,type:ANIME){ relations{ edges{ " +
                "relationType node{ id idMal format episodes " +
                "title{romaji english native} coverImage{large} } } } } }",
            mapOf("id" to anilistId),
        )
        val rel = (d?.get("Media") as? Map<*, *>)?.get("relations") as? Map<*, *>
        val list = rel?.get("edges") as? List<*> ?: return emptyList()
        val out = ArrayList<AniListSeasonNeighbour>(list.size)
        for (e in list) {
            val edge = e as? Map<*, *> ?: continue
            val node = edge["node"] as? Map<*, *> ?: continue
            val title = aniListTitle(node["title"], titleLanguagePref)
            val id = (node["id"] as? Number)?.toInt()
            if (title.isNullOrEmpty() || id == null) continue
            out.add(
                AniListSeasonNeighbour(
                    relation = (edge["relationType"] as? String).orEmpty(),
                    id = id,
                    idMal = (node["idMal"] as? Number)?.toInt(),
                    format = node["format"] as? String,
                    title = title,
                    cover = (node["coverImage"] as? Map<*, *>)?.get("large") as? String,
                    episodes = (node["episodes"] as? Number)?.toInt(),
                ),
            )
        }
        return out
    }

    suspend fun mediaExtras(idMal: Int): EnrichmentExtras {
        val d = gql(
            "query(\$idMal:Int){ Media(idMal:\$idMal,type:ANIME){ $EXTRAS_SELECTION } }",
            mapOf("idMal" to idMal),
        )
        val media = d?.get("Media") as? Map<*, *> ?: return EnrichmentExtras()
        return parseExtras(media)
    }

    suspend fun animeStaff(idMal: Int): Map<String, Any?>? {
        val d = gql(
            "query(\$idMal:Int){ Media(idMal:\$idMal,type:ANIME){ " +
                "staff(sort:[RELEVANCE],perPage:25){ edges{ role node{ name{ full } } } } } }",
            mapOf("idMal" to idMal),
        )
        val raw = d?.get("Media") as? Map<*, *> ?: return null
        val out = LinkedHashMap<String, Any?>(raw.size)
        for ((k, v) in raw) {
            if (k is String) out[k] = v
        }
        return out
    }

    suspend fun readingExtras(idMal: Int): EnrichmentExtras {
        val d = gql(
            "query(\$idMal:Int){ Media(idMal:\$idMal,type:MANGA){ $READING_EXTRAS_SELECTION } }",
            mapOf("idMal" to idMal),
        )
        val media = d?.get("Media") as? Map<*, *> ?: return EnrichmentExtras()
        val base = parseExtras(media, keepTypes = setOf("MANGA", "ANIME"))
        return EnrichmentExtras(
            cast = base.cast + parseStaff(media),
            relations = base.relations,
        )
    }

    suspend fun mediaExtrasBySearch(search: String): EnrichmentExtras {
        var r = searchExtras(search)
        if (r.cast.isEmpty() && r.relations.isEmpty()) {
            val cleaned = cleanSearchTitle(search)
            if (cleaned.isNotEmpty() && cleaned != search) {
                r = searchExtras(cleaned)
            }
        }
        return r
    }

    suspend fun idMalByTitle(title: String): Int? {
        suspend fun tryOne(s: String): Int? {
            val d = gql(
                "query(\$search:String){ Media(search:\$search,type:ANIME){ idMal } }",
                mapOf("search" to s),
            )
            val media = d?.get("Media") as? Map<*, *>
            return (media?.get("idMal") as? Number)?.toInt()
        }
        var id = tryOne(title)
        if (id == null) {
            val cleaned = cleanSearchTitle(title)
            if (cleaned.isNotEmpty() && cleaned != title) {
                id = tryOne(cleaned)
            }
        }
        return id
    }

    private suspend fun searchExtras(search: String): EnrichmentExtras {
        val d = gql(
            "query(\$search:String){ Media(search:\$search,type:ANIME){ $EXTRAS_SELECTION } }",
            mapOf("search" to search),
        )
        val media = d?.get("Media") as? Map<*, *> ?: return EnrichmentExtras()
        return parseExtras(media)
    }

    fun parseExtrasForTest(
        media: Map<*, *>,
        keepTypes: Set<String> = setOf("ANIME"),
    ): EnrichmentExtras = parseExtras(media, keepTypes)

    private fun parseExtras(
        media: Map<*, *>,
        keepTypes: Set<String> = setOf("ANIME"),
    ): EnrichmentExtras {
        val cast = ArrayList<CastMember>()
        val cEdges = (media["characters"] as? Map<*, *>)?.get("edges") as? List<*>
        if (cEdges != null) {
            for (e in cEdges) {
                val edge = e as? Map<*, *> ?: continue
                val node = edge["node"] as? Map<*, *> ?: continue
                val name = (node["name"] as? Map<*, *>)?.get("full") as? String
                if (name.isNullOrEmpty()) continue
                val img = (node["image"] as? Map<*, *>)?.get("medium") as? String
                val vas = edge["voiceActors"] as? List<*>
                val firstVa = vas?.firstOrNull() as? Map<*, *>
                val va = (firstVa?.get("name") as? Map<*, *>)?.get("full") as? String
                val charId = (node["id"] as? Number)?.toInt()
                cast.add(
                    CastMember(
                        name = name,
                        role = va,
                        photo = img,
                        person = charId?.let {
                            PersonRef(
                                id = it,
                                source = PersonSource.ANILIST_CHARACTER,
                                name = name,
                                photo = img,
                            )
                        },
                    ),
                )
            }
        }

        val relations = ArrayList<MediaRelation>()
        val rEdges = (media["relations"] as? Map<*, *>)?.get("edges") as? List<*>
        if (rEdges != null) {
            for (e in rEdges) {
                val edge = e as? Map<*, *> ?: continue
                val node = edge["node"] as? Map<*, *> ?: continue
                val nodeType = node["type"] as? String
                if (nodeType !in keepTypes) continue
                val t = node["title"] as? Map<*, *>
                val romaji = t?.get("romaji") as? String
                val title = aniListTitle(t, titleLanguagePref)
                if (title.isNullOrEmpty()) continue
                val cover = (node["coverImage"] as? Map<*, *>)?.get("large") as? String
                relations.add(
                    MediaRelation(
                        title = title,
                        romaji = romaji,
                        cover = cover,
                        relation = relationLabel(
                            edge["relationType"] as? String,
                            node["format"] as? String,
                        ),
                        malId = (node["idMal"] as? Number)?.toInt(),
                        anilistId = (node["id"] as? Number)?.toInt(),
                        isReading = nodeType == "MANGA",
                    ),
                )
            }
        }

        val recEdges = (media["recommendations"] as? Map<*, *>)?.get("edges") as? List<*>
        if (recEdges != null) {
            val seen = relations.mapTo(HashSet()) { it.title }
            for (e in recEdges) {
                val edge = e as? Map<*, *> ?: continue
                val node = edge["node"] as? Map<*, *> ?: continue
                val rec = node["mediaRecommendation"] as? Map<*, *> ?: continue
                val recType = rec["type"] as? String
                if (recType !in keepTypes) continue
                val t = rec["title"] as? Map<*, *>
                val title = aniListTitle(t, titleLanguagePref)
                if (title.isNullOrEmpty() || !seen.add(title)) continue
                relations.add(
                    MediaRelation(
                        title = title,
                        romaji = t?.get("romaji") as? String,
                        cover = (rec["coverImage"] as? Map<*, *>)?.get("large") as? String,
                        relation = "Recommended",
                        malId = (rec["idMal"] as? Number)?.toInt(),
                        anilistId = (rec["id"] as? Number)?.toInt(),
                        isReading = recType == "MANGA",
                    ),
                )
            }
        }
        return EnrichmentExtras(cast = cast, relations = relations)
    }

    suspend fun saveProgress(
        mediaId: Int,
        progress: Int,
        status: String,
    ): Boolean {
        val d = gql(
            "mutation(\$mediaId:Int,\$progress:Int,\$status:MediaListStatus){" +
                " SaveMediaListEntry(mediaId:\$mediaId, progress:\$progress, status:\$status){ id progress status } }",
            mapOf("mediaId" to mediaId, "progress" to progress, "status" to status),
            auth = true,
        )
        return d?.get("SaveMediaListEntry") is Map<*, *>
    }

    suspend fun saveStatus(mediaId: Int, status: String): Boolean {
        val d = gql(
            "mutation(\$mediaId:Int,\$status:MediaListStatus){" +
                " SaveMediaListEntry(mediaId:\$mediaId, status:\$status){ id status } }",
            mapOf("mediaId" to mediaId, "status" to status),
            auth = true,
        )
        return d?.get("SaveMediaListEntry") is Map<*, *>
    }

    suspend fun deleteEntry(mediaId: Int): Boolean {
        val d = gql(
            "query(\$mediaId:Int){ Media(id:\$mediaId){ mediaListEntry{ id } } }",
            mapOf("mediaId" to mediaId),
            auth = true,
        )
        val entry = (d?.get("Media") as? Map<*, *>)?.get("mediaListEntry") as? Map<*, *>
        val id = (entry?.get("id") as? Number)?.toInt() ?: return true
        val r = gql(
            "mutation(\$id:Int){ DeleteMediaListEntry(id:\$id){ deleted } }",
            mapOf("id" to id),
            auth = true,
        )
        return (r?.get("DeleteMediaListEntry") as? Map<*, *>)?.get("deleted") == true
    }

    suspend fun mediaEntry(
        mediaId: Int,
        kind: MediaKind = MediaKind.ANIME,
    ): Map<String, Any?>? {
        val d = gql(mediaEntryQuery(kind), mapOf("id" to mediaId), auth = true)
        val raw = d?.get("Media") as? Map<*, *> ?: return null
        val out = LinkedHashMap<String, Any?>(raw.size)
        for ((k, v) in raw) {
            if (k is String) out[k] = v
        }
        return out
    }

    suspend fun saveEntry(
        mediaId: Int,
        status: String? = null,
        progress: Int? = null,
        scoreRaw: Int? = null,
        isPrivate: Boolean? = null,
    ): Boolean {
        val varDefs = mutableListOf("\$mediaId:Int")
        val args = mutableListOf("mediaId:\$mediaId")
        val vars = linkedMapOf<String, Any?>("mediaId" to mediaId)
        if (status != null) {
            varDefs.add("\$status:MediaListStatus")
            args.add("status:\$status")
            vars["status"] = status
        }
        if (progress != null) {
            varDefs.add("\$progress:Int")
            args.add("progress:\$progress")
            vars["progress"] = progress
        }
        if (scoreRaw != null) {
            varDefs.add("\$scoreRaw:Int")
            args.add("scoreRaw:\$scoreRaw")
            vars["scoreRaw"] = scoreRaw
        }
        if (isPrivate != null) {
            varDefs.add("\$private:Boolean")
            args.add("private:\$private")
            vars["private"] = isPrivate
        }
        val d = gql(
            "mutation(${varDefs.joinToString(",")}){ SaveMediaListEntry(${args.joinToString(", ")}){ id } }",
            vars,
            auth = true,
        )
        return d?.get("SaveMediaListEntry") is Map<*, *>
    }

    suspend fun searchMedia(
        query: String,
        perPage: Int = 12,
        kind: MediaKind = MediaKind.ANIME,
        novelFormat: Boolean = false,
    ): List<Map<String, Any?>> {
        val d = gql(
            searchMediaQuery(kind, novelFormat = novelFormat),
            mapOf("q" to query, "n" to perPage),
        )
        val media = (d?.get("Page") as? Map<*, *>)?.get("media") as? List<*> ?: return emptyList()
        val out = ArrayList<Map<String, Any?>>(media.size)
        for (m in media) {
            if (m is Map<*, *>) {
                val map = LinkedHashMap<String, Any?>(m.size)
                for ((k, v) in m) {
                    if (k is String) map[k] = v
                }
                out.add(map)
            }
        }
        return out
    }

    /** Adapts this [AniListApi] for [com.example.core.metadata.MetadataEnrichment]. */
    fun asEnrichmentGateway(): EnrichmentAniListGateway = object : EnrichmentAniListGateway {
        override suspend fun mediaByMalId(malId: Int): EnrichmentAniListMedia? =
            this@AniListApi.mediaByMalId(malId)?.let { EnrichmentAniListMedia(it.id, it.episodes) }

        override suspend fun idMalByTitle(title: String): Int? =
            this@AniListApi.idMalByTitle(title)

        override suspend fun searchMedia(title: String): List<Map<String, Any?>> =
            this@AniListApi.searchMedia(title)

        override suspend fun readingExtras(malId: Int): EnrichmentExtras =
            this@AniListApi.readingExtras(malId)

        override suspend fun readingExtrasBySearch(title: String): EnrichmentExtras =
            this@AniListApi.readingExtrasBySearch(title)

        override suspend fun mediaExtras(malId: Int): EnrichmentExtras =
            this@AniListApi.mediaExtras(malId)

        override suspend fun mediaExtrasBySearch(title: String): EnrichmentExtras =
            this@AniListApi.mediaExtrasBySearch(title)

        override suspend fun animeStaff(malId: Int): Map<String, Any?>? =
            this@AniListApi.animeStaff(malId)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val PARENS_BRACKETS_RE = Regex("[(\\[][^)\\]]*[)\\]]")
        private val MULTI_SPACE_RE = Regex("\\s+")

        private const val EXTRAS_SELECTION =
            "characters(sort:[ROLE,RELEVANCE],perPage:24){ edges{ role " +
                "node{ id name{full} image{medium} } " +
                "voiceActors(language:JAPANESE,sort:[RELEVANCE]){ name{full} } } } " +
                "relations{ edges{ relationType " +
                "node{ id idMal type format title{romaji english native} coverImage{large} } } } " +
                "recommendations(sort:RATING_DESC,perPage:16){ edges{ node{ mediaRecommendation{ id idMal type format title{romaji english native} coverImage{large} } } } }"

        private const val READING_EXTRAS_SELECTION =
            "characters(sort:[ROLE,RELEVANCE],perPage:24){ edges{ role " +
                "node{ id name{full} image{medium} } } } " +
                "staff(sort:[RELEVANCE],perPage:6){ edges{ role " +
                "node{ id name{full} image{medium} } } } " +
                "relations{ edges{ relationType " +
                "node{ id idMal type format title{romaji english native} coverImage{large} } } } " +
                "recommendations(sort:RATING_DESC,perPage:16){ edges{ node{ mediaRecommendation{ id idMal type format title{romaji english native} coverImage{large} } } } }"

        private fun cleanSearchTitle(t: String): String = t
            .replace(PARENS_BRACKETS_RE, " ")
            .replace(MULTI_SPACE_RE, " ")
            .trim()

        private fun relationLabel(type: String?, format: String?): String {
            if (type.isNullOrEmpty()) return format ?: "Related"
            val t = type.replace('_', ' ').lowercase()
            return if (t.isEmpty()) "Related" else t[0].uppercaseChar() + t.substring(1)
        }

        private fun toJsonObject(map: Map<String, Any?>): JSONObject {
            val obj = JSONObject()
            for ((k, v) in map) {
                obj.put(k, toJsonValue(v))
            }
            return obj
        }

        private fun toJsonValue(v: Any?): Any = when (v) {
            null -> JSONObject.NULL
            is Map<*, *> -> {
                val obj = JSONObject()
                for ((mk, mv) in v) {
                    if (mk != null) obj.put(mk.toString(), toJsonValue(mv))
                }
                obj
            }
            is Iterable<*> -> {
                val arr = JSONArray()
                for (item in v) arr.put(toJsonValue(item))
                arr
            }
            else -> v
        }

        internal fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = jsonValueToKotlin(obj.opt(key))
            }
            return map
        }

        private fun jsonValueToKotlin(v: Any?): Any? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> jsonObjectToMap(v)
            is JSONArray -> List(v.length()) { i -> jsonValueToKotlin(v.opt(i)) }
            else -> v
        }
    }
}
