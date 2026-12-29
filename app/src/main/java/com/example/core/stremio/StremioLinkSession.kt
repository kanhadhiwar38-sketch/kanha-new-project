/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Adapted from PR #232 by Goutam Bohra (frmewtwo).
 * Migrated 1:1 from: lib/core/stremio/stremio_link_session.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.debrid.TorboxStreamChoiceRef
import com.example.core.debrid.TorboxStreamInfoRef
import com.example.core.nuvio.NuvioCancelToken
import com.example.core.nuvio.NuvioQuery
import com.example.core.nuvio.StremioNuvioHints
import com.example.core.nuvio.isNuvioId
import com.example.core.nuvio.nuvioLinkInstallationDescriptors
import com.example.core.nuvio.nuvioLinkQuery
import com.example.core.nuvio.nuvioLinkVideoSources
import com.example.core.nuvio.nuvioLinksAvailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One playable row inside an addon group, carrying the complete stream so the
 * selected response is not resolved again.
 */
data class StremioLinkChoice(
    val installationId: String,
    val ref: StremioRef,
    val stream: StremioStream,
    override val label: String,
    val inline: Boolean = false,
) : TorboxStreamChoiceRef {
    override val streamRef: TorboxStreamInfoRef
        get() = stream
}

enum class StremioLinkGroupState {
    PENDING,
    READY,
    EMPTY,
    ERROR,
    STALE,
}

data class StremioLinkGroup(
    val installation: StremioInstallation,
    val choices: List<StremioLinkChoice> = emptyList(),
    val state: StremioLinkGroupState = StremioLinkGroupState.PENDING,
    val error: String? = null,
) {
    val hasPlayable: Boolean
        get() = choices.isNotEmpty()
}

/**
 * One sheet's link collection. Owns the four-active-request cap and makes a
 * disposed session unable to emit or start queued work.
 */
class StremioLinkSession private constructor(
    private val manager: StremioManager,
    private val ref: StremioRef,
    inlineStreams: List<StremioStream>,
    private val activeLimit: Int,
    includeNuvio: Boolean,
    nuvioHints: StremioNuvioHints?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val groupsMap = LinkedHashMap<String, StremioLinkGroup>()
    private val revisions = HashMap<String, Int>()
    private val inlineMap = HashMap<String, List<StremioLinkChoice>>()
    private val queue = ArrayDeque<StremioInstallation>()
    private val groupChannel = Channel<StremioLinkGroup>(Channel.UNLIMITED)
    private val doneSignal = CompletableDeferred<Unit>()

    private var nuvioCancel: NuvioCancelToken? = null
    private var activeCount = 0

    @Volatile
    private var disposed = false

    val groups: Flow<StremioLinkGroup> = groupChannel.receiveAsFlow()

    suspend fun currentGroups(): List<StremioLinkGroup> = lock.withLock {
        groupsMap.values.toList()
    }

    suspend fun awaitDone() {
        doneSignal.await()
    }

    fun isCurrent(choice: StremioLinkChoice): Boolean {
        if (isNuvioId(choice.installationId)) {
            return !disposed &&
                groupsMap.containsKey(choice.installationId) &&
                nuvioLinksAvailable
        }
        val current = manager.byId(choice.installationId)
        return !disposed &&
            current != null &&
            current.enabled &&
            current.revision == revisions[choice.installationId]
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        nuvioCancel?.cancel()
        nuvioCancel = null
        if (!doneSignal.isCompleted) doneSignal.complete(Unit)
        groupChannel.close()
        scope.cancel()
    }

    init {
        val origin = manager.byId(ref.installationId)
        val eligible = manager.enabled.filter {
            it.supports("stream") && it.accepts(ref.type, ref.itemId)
        }.toMutableList()
        if (origin != null &&
            origin.enabled &&
            inlineStreams.isNotEmpty() &&
            eligible.none { it.id == origin.id }
        ) {
            eligible.add(0, origin)
        }
        for (installation in eligible) {
            revisions[installation.id] = installation.revision
            groupsMap[installation.id] = StremioLinkGroup(installation = installation)
            val isOrigin = installation.id == ref.installationId
            if (isOrigin && inlineStreams.isNotEmpty()) {
                val choices = buildChoices(installation, inlineStreams, inline = true)
                inlineMap[installation.id] = choices
                groupsMap[installation.id] = StremioLinkGroup(
                    installation = installation,
                    choices = choices,
                    state = if (choices.isEmpty()) StremioLinkGroupState.EMPTY else StremioLinkGroupState.READY,
                )
            }
            if (installation.supports("stream")) {
                queue.addLast(installation)
            }
        }
        scope.launch {
            if (disposed) return@launch
            lock.withLock {
                for (group in groupsMap.values) {
                    if (group.hasPlayable) groupChannel.trySend(group)
                }
                if (includeNuvio && nuvioLinksAvailable) {
                    val token = NuvioCancelToken()
                    nuvioCancel = token
                    scope.launch { runNuvio(token, nuvioHints) }
                }
                pumpLocked()
            }
        }
    }

    private suspend fun runNuvio(cancel: NuvioCancelToken, hints: StremioNuvioHints?) {
        try {
            val query = nuvioLinkQuery(ref, hints)
            if (query != null && !cancel.isCancelled && nuvioLinksAvailable) {
                val installations = nuvioLinkInstallationDescriptors().map { desc ->
                    StremioInstallation(
                        id = desc.id,
                        name = desc.name,
                        version = "1.0.0",
                        manifestId = desc.id,
                        types = emptyList(),
                        idPrefixes = emptyList(),
                        resources = emptyList(),
                        catalogs = emptyList(),
                        enabled = true,
                        revision = 0,
                        createdAt = 0L,
                        urlDigest = "",
                    )
                }
                coroutineScope {
                    installations.map { inst ->
                        async { runNuvioGroup(inst, query, cancel) }
                    }.awaitAll()
                }
            }
        } finally {
            lock.withLock {
                nuvioCancel = null
                finishIfIdleLocked()
            }
        }
    }

    private suspend fun runNuvioGroup(
        installation: StremioInstallation,
        query: NuvioQuery,
        cancel: NuvioCancelToken,
    ) {
        emit(StremioLinkGroup(installation = installation))
        try {
            val videoSources = nuvioLinkVideoSources(query, cancel, target = installation.id)
            val streams = videoSources.map { vs ->
                StremioStream(
                    kind = StremioStreamKind.DIRECT,
                    url = vs.url,
                    headers = vs.headers ?: emptyMap(),
                    name = vs.quality ?: vs.label,
                    description = vs.label,
                    bingeGroup = vs.bingeGroup,
                    subtitles = vs.subtitles.map { sub ->
                        StremioSubtitle(url = sub.url, lang = sub.lang, format = sub.format)
                    },
                )
            }
            val choices = buildChoices(installation, streams)
            emit(
                StremioLinkGroup(
                    installation = installation,
                    choices = choices,
                    state = if (choices.isEmpty()) StremioLinkGroupState.EMPTY else StremioLinkGroupState.READY,
                ),
            )
        } catch (_: Throwable) {
            emit(
                StremioLinkGroup(
                    installation = installation,
                    state = StremioLinkGroupState.ERROR,
                ),
            )
        }
    }

    private fun pumpLocked() {
        while (!disposed && activeCount < activeLimit && queue.isNotEmpty()) {
            val installation = queue.removeFirst()
            activeCount++
            scope.launch { runAddon(installation) }
        }
        finishIfIdleLocked()
    }

    private suspend fun runAddon(installation: StremioInstallation) {
        val rev = revisions[installation.id] ?: 0
        try {
            val rawStreams = manager.streams(
                id = installation.id,
                type = ref.type,
                itemId = ref.requestId,
            )
            val streams = resolveYoutube(rawStreams)
            if (disposed) return
            val current = manager.byId(installation.id)
            if (current == null || !current.enabled || current.revision != rev) {
                emit(
                    StremioLinkGroup(
                        installation = installation,
                        state = StremioLinkGroupState.STALE,
                        error = "Addon changed — reopen the links",
                    ),
                )
                return
            }
            val choices = mergeChoices(installation.id, buildChoices(installation, streams))
            emit(
                StremioLinkGroup(
                    installation = installation,
                    choices = choices,
                    state = if (choices.isEmpty()) StremioLinkGroupState.EMPTY else StremioLinkGroupState.READY,
                ),
            )
        } catch (e: StremioFailure) {
            if (!disposed) {
                emit(
                    StremioLinkGroup(
                        installation = installation,
                        state = StremioLinkGroupState.ERROR,
                        error = e.message,
                    ),
                )
            }
        } catch (_: Throwable) {
            if (!disposed) {
                emit(
                    StremioLinkGroup(
                        installation = installation,
                        state = StremioLinkGroupState.ERROR,
                        error = "Addon failed",
                    ),
                )
            }
        } finally {
            lock.withLock {
                activeCount--
                if (!disposed) pumpLocked()
            }
        }
    }

    private suspend fun resolveYoutube(streams: List<StremioStream>): List<StremioStream> =
        coroutineScope {
            streams.map { stream ->
                async {
                    if (stream.kind == StremioStreamKind.YOUTUBE && stream.ytId != null) {
                        val url = runCatching { youtubeUrl(stream.ytId) }.getOrNull()
                        if (url == null) {
                            null
                        } else {
                            StremioStream(
                                kind = StremioStreamKind.DIRECT,
                                url = url,
                                name = stream.name,
                                description = stream.description,
                                bingeGroup = stream.bingeGroup,
                                subtitles = stream.subtitles,
                            )
                        }
                    } else {
                        stream
                    }
                }
            }.awaitAll().filterNotNull()
        }

    private fun mergeChoices(
        installationId: String,
        fetched: List<StremioLinkChoice>,
    ): List<StremioLinkChoice> {
        val inline = inlineMap[installationId]
        if (inline.isNullOrEmpty()) return fetched
        val seen = LinkedHashSet<String>()
        return (inline + fetched).filter { seen.add(dedupeKey(it.stream)) }
    }

    private fun buildChoices(
        installation: StremioInstallation,
        streams: List<StremioStream>,
        inline: Boolean = false,
    ): List<StremioLinkChoice> {
        val seen = LinkedHashSet<String>()
        val choices = ArrayList<StremioLinkChoice>()
        for (stream in streams) {
            if (!stream.isPlayable) continue
            val key = dedupeKey(stream)
            if (!seen.add(key)) continue
            choices.add(
                StremioLinkChoice(
                    installationId = installation.id,
                    ref = ref,
                    stream = stream,
                    label = formatLabel(stream),
                    inline = inline,
                ),
            )
        }
        return choices.toList()
    }

    private fun dedupeKey(stream: StremioStream): String {
        val sortedHeaders = stream.headers.entries.sortedBy { it.key }
        return listOf(
            stream.kind.name,
            stream.url ?: "",
            stream.infoHash ?: "",
            stream.fileIndex?.toString() ?: "",
            sortedHeaders.joinToString("&") { "${it.key}=${it.value}" },
            stream.subtitles.joinToString(",") { it.url },
        ).joinToString("|")
    }

    private fun formatLabel(stream: StremioStream): String {
        val parts = buildList {
            if (!stream.name.isNullOrEmpty()) add(stream.name)
            if (!stream.description.isNullOrEmpty()) add(stream.description)
        }
        return if (parts.isEmpty()) "Stream" else parts.joinToString(" · ")
    }

    private suspend fun emit(group: StremioLinkGroup) {
        lock.withLock {
            if (disposed) return
            groupsMap[group.installation.id] = group
            groupChannel.trySend(group)
            finishIfIdleLocked()
        }
    }

    private fun finishIfIdleLocked() {
        if (disposed || doneSignal.isCompleted) return
        if (activeCount == 0 && queue.isEmpty() && nuvioCancel == null) {
            doneSignal.complete(Unit)
        }
    }

    companion object {
        /** Hook wired by `TrailerService` once `lib/core/trailer/` lands. */
        @Volatile
        var youtubeUrl: suspend (id: String) -> String? = { null }

        fun start(
            manager: StremioManager,
            ref: StremioRef,
            inlineStreams: List<StremioStream> = emptyList(),
            activeLimit: Int = 4,
            includeNuvio: Boolean = false,
            nuvioHints: StremioNuvioHints? = null,
        ): StremioLinkSession = StremioLinkSession(
            manager = manager,
            ref = ref,
            inlineStreams = inlineStreams,
            activeLimit = activeLimit,
            includeNuvio = includeNuvio,
            nuvioHints = nuvioHints,
        )
    }
}
