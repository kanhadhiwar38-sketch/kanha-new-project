/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/metadata/people_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.metadata

import com.example.core.models.PersonProfile
import com.example.core.models.PersonRef
import com.example.core.models.PersonSource
import com.example.core.models.PersonWork
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Loads person pages — anime characters + voice actors/staff from AniList,
 * movie/TV people from TMDB. Read-only, best-effort: any miss/failure returns
 * null and the page shows its error state. The TMDB `api_key` is expected to
 * be attached by the shared [OkHttpClient] interceptor.
 */
class PeopleService(
    private val client: OkHttpClient,
    moshi: Moshi = Moshi.Builder().build(),
) {
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
    )

    suspend fun load(ref: PersonRef): PersonProfile? = when (ref.source) {
        PersonSource.ANILIST_CHARACTER -> loadCharacter(ref.id)
        PersonSource.ANILIST_STAFF -> loadStaff(ref.id)
        PersonSource.TMDB -> loadTmdbPerson(ref.id)
    }

    // ── AniList ──────────────────────────────────────────────────────────────

    private suspend fun gql(query: String, vars: Map<String, Any?>): Map<String, Any?>? =
        withContext(Dispatchers.IO) {
            val payload = mapAdapter.toJson(mapOf("query" to query, "variables" to vars))
            val req = Request.Builder()
                .url(ANILIST_URL)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            try {
                client.newCall(req).execute().use { res ->
                    if (res.code >= 500) return@withContext null
                    val body = res.body?.string() ?: return@withContext null
                    val root = mapAdapter.fromJson(body) ?: return@withContext null
                    @Suppress("UNCHECKED_CAST")
                    (root["data"] as? Map<String, Any?>)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

    private suspend fun loadCharacter(id: Int): PersonProfile? {
        val q = "query(\$id:Int){ Character(id:\$id){ " +
            "name{ full native } image{ large } description(asHtml:false) " +
            // No type filter: a manga character's appearances ARE manga.
            "media(sort:[POPULARITY_DESC],perPage:25){ edges{ characterRole " +
            "node{ id idMal type title{ romaji english } coverImage{ large } } " +
            "voiceActors(language:JAPANESE){ id name{ full } image{ large } } } } } }"
        val d = gql(q, mapOf("id" to id))
        val c = d?.get("Character") as? Map<*, *> ?: return null

        val works = ArrayList<PersonWork>()
        val vaById = LinkedHashMap<Int, PersonRef>()
        val edges = (c["media"] as? Map<*, *>)?.get("edges") as? List<*>
        if (edges != null) {
            for (entry in edges) {
                val e = entry as? Map<*, *> ?: continue
                val node = e["node"] as? Map<*, *>
                val title = aniTitle(node)
                if (title != null) {
                    works.add(
                        PersonWork(
                            title = title,
                            romaji = aniRomaji(node),
                            cover = aniImage(node, "coverImage"),
                            subtitle = titleCase(e["characterRole"] as? String),
                            malId = aniMalId(node),
                            anilistId = aniId(node),
                            isReading = node?.get("type") == "MANGA",
                        ),
                    )
                }
                val vas = e["voiceActors"] as? List<*>
                if (vas != null) {
                    for (v in vas) {
                        val ref = staffRef(v) ?: continue
                        vaById.putIfAbsent(ref.id, ref)
                    }
                }
            }
        }

        return PersonProfile(
            name = aniName(c) ?: "Character",
            nativeName = aniNative(c),
            photo = aniImage(c, "image"),
            description = plain(c["description"] as? String),
            subtitle = "Character",
            works = works,
            related = vaById.values.toList(),
        )
    }

    private suspend fun loadStaff(id: Int): PersonProfile? {
        val q = "query(\$id:Int){ Staff(id:\$id){ " +
            "name{ full native } image{ large } description(asHtml:false) " +
            "primaryOccupations " +
            "characterMedia(sort:[POPULARITY_DESC],perPage:25){ edges{ " +
            "characters{ name{ full } } " +
            "node{ id idMal type title{ romaji english } coverImage{ large } } } } " +
            // What this person MADE (authors/directors) alongside who they voiced.
            "staffMedia(sort:[POPULARITY_DESC],perPage:25){ edges{ staffRole " +
            "node{ id idMal type title{ romaji english } coverImage{ large } } } } } }"
        val d = gql(q, mapOf("id" to id))
        val s = d?.get("Staff") as? Map<*, *> ?: return null

        val works = ArrayList<PersonWork>()
        val seenTitles = HashSet<String>()

        val edges = (s["characterMedia"] as? Map<*, *>)?.get("edges") as? List<*>
        if (edges != null) {
            for (entry in edges) {
                val e = entry as? Map<*, *> ?: continue
                val node = e["node"] as? Map<*, *>
                val title = aniTitle(node) ?: continue
                var character: String? = null
                val chars = e["characters"] as? List<*>
                val firstChar = chars?.firstOrNull() as? Map<*, *>
                val charName = firstChar?.get("name") as? Map<*, *>
                if (charName != null) {
                    character = charName["full"] as? String
                }
                if (!seenTitles.add(title)) continue
                works.add(
                    PersonWork(
                        title = title,
                        romaji = aniRomaji(node),
                        cover = aniImage(node, "coverImage"),
                        subtitle = character,
                        malId = aniMalId(node),
                        anilistId = aniId(node),
                        isReading = node?.get("type") == "MANGA",
                    ),
                )
            }
        }

        // Dedup staffMedia against characterMedia so dual roles aren't listed twice.
        val staffEdges = (s["staffMedia"] as? Map<*, *>)?.get("edges") as? List<*>
        if (staffEdges != null) {
            for (entry in staffEdges) {
                val e = entry as? Map<*, *> ?: continue
                val node = e["node"] as? Map<*, *>
                val title = aniTitle(node) ?: continue
                if (!seenTitles.add(title)) continue
                works.add(
                    PersonWork(
                        title = title,
                        romaji = aniRomaji(node),
                        cover = aniImage(node, "coverImage"),
                        subtitle = e["staffRole"] as? String,
                        malId = aniMalId(node),
                        anilistId = aniId(node),
                        isReading = node?.get("type") == "MANGA",
                    ),
                )
            }
        }

        val occ = s["primaryOccupations"] as? List<*>
        val subtitle = occ?.firstOrNull()?.toString()

        return PersonProfile(
            name = aniName(s) ?: "Staff",
            nativeName = aniNative(s),
            photo = aniImage(s, "image"),
            description = plain(s["description"] as? String),
            subtitle = subtitle,
            works = works,
        )
    }

    private fun staffRef(v: Any?): PersonRef? {
        val map = v as? Map<*, *> ?: return null
        val id = (map["id"] as? Number)?.toInt() ?: return null
        val name = (map["name"] as? Map<*, *>)?.get("full") as? String ?: return null
        if (name.isEmpty()) return null
        return PersonRef(
            id = id,
            source = PersonSource.ANILIST_STAFF,
            name = name,
            photo = aniImage(map, "image"),
        )
    }

    private fun aniName(m: Map<*, *>): String? =
        (m["name"] as? Map<*, *>)?.get("full") as? String

    private fun aniNative(m: Map<*, *>): String? {
        val n = (m["name"] as? Map<*, *>)?.get("native") as? String
        return n?.takeIf { it.isNotEmpty() }
    }

    private fun aniTitle(node: Map<*, *>?): String? {
        val t = node?.get("title") as? Map<*, *> ?: return null
        val title = (t["english"] ?: t["romaji"]) as? String
        return title?.takeIf { it.isNotEmpty() }
    }

    private fun aniRomaji(node: Map<*, *>?): String? {
        val t = node?.get("title") as? Map<*, *> ?: return null
        val r = t["romaji"] as? String
        return r?.takeIf { it.isNotEmpty() }
    }

    private fun aniImage(m: Map<*, *>?, key: String): String? {
        val nested = m?.get(key) as? Map<*, *> ?: return null
        val img = (nested["large"] ?: nested["medium"]) as? String
        return img?.takeIf { it.isNotEmpty() }
    }

    private fun aniMalId(node: Map<*, *>?): Int? =
        (node?.get("idMal") as? Number)?.toInt()

    private fun aniId(node: Map<*, *>?): Int? =
        (node?.get("id") as? Number)?.toInt()

    // ── TMDB ─────────────────────────────────────────────────────────────────

    private suspend fun loadTmdbPerson(id: Int): PersonProfile? {
        val person = get("$TMDB_BASE/person/$id") ?: return null
        val name = person["name"] as? String ?: return null
        if (name.isEmpty()) return null

        val works = ArrayList<PersonWork>()
        val credits = get("$TMDB_BASE/person/$id/combined_credits")
        val castList = credits?.get("cast") as? List<*>
        if (castList != null) {
            val sorted = castList
                .filterIsInstance<Map<*, *>>()
                .sortedByDescending { (it["popularity"] as? Number)?.toDouble() ?: 0.0 }
            for (c in sorted.take(30)) {
                val title = (c["title"] ?: c["name"]) as? String ?: continue
                if (title.isEmpty()) continue
                val poster = c["poster_path"] as? String
                works.add(
                    PersonWork(
                        title = title,
                        cover = if (!poster.isNullOrEmpty()) "$TMDB_IMG/w342$poster" else null,
                        subtitle = tmdbRole(c),
                        tmdbId = (c["id"] as? Number)?.toInt(),
                        tmdbIsTv = c["media_type"] == "tv",
                    ),
                )
            }
        }

        val profile = person["profile_path"] as? String
        val biography = (person["biography"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        return PersonProfile(
            name = name,
            photo = if (!profile.isNullOrEmpty()) "$TMDB_IMG/w300$profile" else null,
            description = biography,
            subtitle = person["known_for_department"] as? String,
            works = works,
        )
    }

    private suspend fun get(url: String): Map<String, Any?>? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().build()
        try {
            client.newCall(req).execute().use { res ->
                if (res.code >= 500) return@withContext null
                val body = res.body?.string() ?: return@withContext null
                mapAdapter.fromJson(body)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val ANILIST_URL = "https://graphql.anilist.co"
        private const val TMDB_BASE = "https://api.themoviedb.org/3"
        private const val TMDB_IMG = "https://image.tmdb.org/t/p"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val TAG_REGEX = Regex("<[^>]+>")
        private val SPOILER_REGEX = Regex("~\\||!~")
        private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")

        /**
         * Derives "Main" / "Supporting" from TMDB billing `order` while
         * preserving the played character's name.
         */
        fun tmdbRole(c: Map<*, *>): String? {
            val played = c["character"] as? String
            val hasName = !played.isNullOrEmpty()
            val order = (c["order"] as? Number)?.toInt() ?: return if (hasName) played else null
            val role = if (order <= 2) "Main" else "Supporting"
            return if (hasName) "$role · $played" else role
        }

        private fun titleCase(s: String?): String? {
            if (s.isNullOrEmpty()) return null
            val t = s.replace('_', ' ').lowercase()
            return t[0].uppercaseChar() + t.substring(1)
        }

        /** Strip AniList's light HTML/markdown so the bio renders as plain text. */
        fun plain(s: String?): String? {
            if (s.isNullOrBlank()) return null
            val out = s
                .replace(BR_REGEX, "\n")
                .replace(TAG_REGEX, "")
                .replace(SPOILER_REGEX, "")
                .replace("__", "")
                .replace(MULTI_NEWLINE_REGEX, "\n\n")
                .trim()
            return out.ifEmpty { null }
        }
    }
}
