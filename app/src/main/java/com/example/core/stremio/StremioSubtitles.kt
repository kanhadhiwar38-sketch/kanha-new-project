/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/stremio/stremio_subtitles.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.stremio

import com.example.core.models.Subtitle
import com.example.core.models.VideoSource
import com.example.core.playback.languageOfSource
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Collects subtitle tracks from every enabled subtitle addon that accepts the
 * title. Bounded by [budgetMs]; a slow or failing subtitle addon never blocks
 * playback, it just contributes no tracks.
 */
suspend fun stremioSubtitlesFor(
    manager: StremioManager,
    ref: StremioRef,
    stream: StremioStream,
    budgetMs: Long = 12_000L,
): List<Subtitle> {
    val installations = manager.enabled.filter { installation ->
        installation.supports("subtitles") &&
            installation.accepts(ref.type, ref.itemId, resourceName = "subtitles")
    }
    val seen = LinkedHashSet<String>()
    val results = ArrayList<Subtitle>()
    val expired = AtomicBoolean(false)

    val finished = withTimeoutOrNull(budgetMs) {
        for (installation in installations) {
            if (expired.get()) break
            try {
                val subtitles = manager.subtitles(
                    id = installation.id,
                    type = ref.type,
                    itemId = ref.requestId,
                    filename = stream.fileName,
                    videoHash = stream.videoHash,
                    videoSize = stream.videoSize,
                )
                if (expired.get()) break
                for (subtitle in subtitles) {
                    if (seen.add(subtitle.url)) {
                        results.add(
                            Subtitle(
                                url = subtitle.url,
                                lang = subtitle.lang,
                                label = languageOfSource(subtitle.lang)?.name ?: subtitle.lang,
                                format = subtitle.format ?: if (installation.manifestId == "org.stremio.opensubtitlesv3") {
                                    "srt"
                                } else {
                                    null
                                },
                                providerName = installation.name,
                            ),
                        )
                    }
                }
            } catch (_: Throwable) {
                // One broken subtitle addon must not cost the playable track.
            }
        }
        true
    }
    if (finished == null) expired.set(true)
    return results.toList()
}

suspend fun stremioSourceWithSubtitles(
    manager: StremioManager,
    ref: StremioRef,
    source: VideoSource,
): VideoSource {
    val extra = stremioSubtitlesFor(
        manager = manager,
        ref = ref,
        stream = manager.subtitleStream(ref, source.url),
    )
    val seen = LinkedHashSet<String>()
    val combined = (source.subtitles + extra).filter { seen.add(it.url) }
    return source.withSubtitles(combined)
}
