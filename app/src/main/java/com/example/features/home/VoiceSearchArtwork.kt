/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/voice_search_artwork.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import kotlin.random.Random

/**
 * Alternates between the voice-search artworks without repeating the
 * immediately preceding pick.
 */
class VoiceSearchArtwork(
    private val random: Random = Random.Default,
) {
    private var previous: String? = null

    fun next(): String {
        val choices = URLS.filter { it != previous }
        val chosen = choices[random.nextInt(choices.size)]
        previous = chosen
        return chosen
    }

    companion object {
        val URLS: List<String> = listOf(
            "https://avatars.zangetsu.online/voice-search/listening-wave.gif",
            "https://avatars.zangetsu.online/voice-search/zoro-hearing-bf88c2298404.gif",
        )
    }
}
