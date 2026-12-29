/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/season_chain.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import android.util.Log
import com.example.core.anilist.AniListApi
import com.example.core.metadata.EpisodeMetadataService
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

private const val SEASON_TAG = "SeasonChain"

/** One season of a franchise, as the Relations tab draws it. */
data class SeasonEntry(
    val number: Int,
    val title: String,
    val anilistId: Int? = null,
    val malId: Int? = null,
    val cover: String? = null,
    val episodes: Int? = null,
    val isCurrent: Boolean = false,
)

private data class ChainNode(
    val id: Int,
    val idMal: Int?,
    val title: String,
    val cover: String?,
    val episodes: Int?,
)

/** Builds the ordered list of seasons around a title. */
class SeasonChain(
    private val api: AniListApi,
    private val meta: EpisodeMetadataService,
) {
    private val cache = ConcurrentHashMap<Int, List<SeasonEntry>>()

    companion object {
        const val MAX_SEASONS: Int = 8
        private val SEASON_FORMATS = setOf("TV", "TV_SHORT", "ONA")

        private fun isSeason(format: String?): Boolean =
            format == null || format in SEASON_FORMATS
    }

    suspend fun of(
        anilistId: Int,
        currentTitle: String,
        currentMalId: Int? = null,
        currentCover: String? = null,
        currentEpisodes: Int? = null,
    ): List<SeasonEntry> {
        cache[anilistId]?.let { return it }

        val before = walk(anilistId, "PREQUEL")
        val after = walk(anilistId, "SEQUEL")
        if (before.isEmpty() && after.isEmpty()) {
            cache[anilistId] = emptyList()
            return emptyList()
        }

        val ordered = buildList {
            addAll(before.asReversed())
            add(ChainNode(anilistId, currentMalId, currentTitle, currentCover, currentEpisodes))
            addAll(after)
        }

        val seasons = numbered(ordered, anilistId)
        if (seasons.isEmpty()) {
            cache[anilistId] = emptyList()
            return emptyList()
        }

        for (s in seasons) {
            if (s.anilistId != null) cache[s.anilistId] = seasons
        }
        Log.d(
            SEASON_TAG,
            "[seasons] $anilistId -> ${seasons.size} seasons (${seasons.joinToString(",") { "${it.number}" }})",
        )
        return seasons
    }

    private suspend fun numbered(
        ordered: List<ChainNode>,
        currentAnilistId: Int,
    ): List<SeasonEntry> {
        fun entry(n: Int, e: ChainNode, current: Boolean) = SeasonEntry(
            number = n,
            title = e.title,
            anilistId = e.id,
            malId = e.idMal,
            cover = e.cover,
            episodes = e.episodes,
            isCurrent = current,
        )

        val real = LinkedHashMap<Int, Int>()
        for (i in ordered.indices) {
            val mal = ordered[i].idMal ?: break
            val n = meta.animeSeasonNumber(mal) ?: break
            real[i] = n
        }

        if (real.size != ordered.size) {
            Log.d(
                SEASON_TAG,
                "[seasons] only ${real.size}/${ordered.size} mapped — numbering by position",
            )
            return ordered.mapIndexed { i, node ->
                entry(i + 1, node, node.id == currentAnilistId)
            }
        }

        val byNumber = LinkedHashMap<Int, Int>()
        for (i in ordered.indices) {
            val n = real.getValue(i)
            val chosen = byNumber[n]
            if (chosen == null || ordered[i].id == currentAnilistId) {
                byNumber[n] = i
            }
        }
        return byNumber.keys.sorted().map { n ->
            val idx = byNumber.getValue(n)
            val node = ordered[idx]
            entry(n, node, node.id == currentAnilistId)
        }
    }

    private suspend fun walk(startId: Int, relation: String): List<ChainNode> {
        val out = ArrayList<ChainNode>()
        val seen = HashSet<Int>().apply { add(startId) }
        var id = startId
        while (out.size < MAX_SEASONS) {
            val neighbours = try {
                api.seasonNeighbours(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.d(SEASON_TAG, "[seasons] walk $relation stopped at $id: $e")
                break
            }
            val next = neighbours.firstOrNull { n ->
                n.relation == relation && isSeason(n.format) && n.id !in seen
            } ?: break
            seen.add(next.id)
            out.add(
                ChainNode(
                    id = next.id,
                    idMal = next.idMal,
                    title = next.title,
                    cover = next.cover,
                    episodes = next.episodes,
                ),
            )
            id = next.id
        }
        return out
    }
}
