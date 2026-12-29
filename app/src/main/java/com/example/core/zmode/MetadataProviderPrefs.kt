/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/zmode/metadata_provider_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.zmode

import com.example.core.anilist.TitleLanguage as AniListTitleLanguage
import com.example.core.anilist.TitleLanguageHooks
import com.example.core.hive.SafeBox
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class AnimeProvider {
    ANILIST,
    MAL,
    ;

    val wireName: String get() = name.lowercase(Locale.ROOT)
}

enum class TitleLanguage {
    ROMAJI,
    ENGLISH,
    NATIVE,
    ;

    val wireName: String get() = name.lowercase(Locale.ROOT)

    fun toAniList(): AniListTitleLanguage = when (this) {
        ROMAJI -> AniListTitleLanguage.ROMAJI
        ENGLISH -> AniListTitleLanguage.ENGLISH
        NATIVE -> AniListTitleLanguage.NATIVE
    }

    companion object {
        fun fromAniList(lang: AniListTitleLanguage): TitleLanguage = when (lang) {
            AniListTitleLanguage.ROMAJI -> ROMAJI
            AniListTitleLanguage.ENGLISH -> ENGLISH
            AniListTitleLanguage.NATIVE -> NATIVE
        }
    }
}

enum class VideoProvider {
    TMDB,
    SIMKL,
    ;

    val wireName: String get() = name.lowercase(Locale.ROOT)
}

enum class PreferredProvider {
    ANILIST,
    MAL,
    TMDB,
    SIMKL,
}

/**
 * The user's metadata provider choice. Also wires [TitleLanguageHooks] so
 * AniList title resolution honours the saved language preference.
 */
class MetadataProviderPrefs private constructor(
    private val box: SafeBox,
) {
    companion object {
        const val BOX_NAME: String = "metadata_provider"
        private const val K_ANIME = "anime"
        private const val K_VIDEO = "video"
        private const val K_TITLE_LANG = "titleLanguage"

        private val _revision = MutableStateFlow(0)
        val revision: StateFlow<Int> = _revision.asStateFlow()

        suspend fun open(): MetadataProviderPrefs =
            createAndBind(openBoxSafely(BOX_NAME))

        fun openBlocking(): MetadataProviderPrefs =
            createAndBind(openBoxSafelyBlocking(BOX_NAME))

        private fun createAndBind(box: SafeBox): MetadataProviderPrefs {
            val prefs = MetadataProviderPrefs(box)
            TitleLanguageHooks.provider = { prefs.titleLanguage.toAniList() }
            TitleLanguageHooks.seedTitleLanguage = { alLang ->
                prefs.seedTitleLanguage(TitleLanguage.fromAniList(alLang))
            }
            return prefs
        }
    }

    val anime: AnimeProvider
        get() = if (box.getString(K_ANIME) == AnimeProvider.MAL.wireName) {
            AnimeProvider.MAL
        } else {
            AnimeProvider.ANILIST
        }

    fun setAnime(p: AnimeProvider) {
        if (p == anime) return
        box.put(K_ANIME, p.wireName)
        _revision.value++
    }

    val video: VideoProvider
        get() = if (box.getString(K_VIDEO) == VideoProvider.SIMKL.wireName) {
            VideoProvider.SIMKL
        } else {
            VideoProvider.TMDB
        }

    fun setVideo(p: VideoProvider) {
        if (p == video) return
        box.put(K_VIDEO, p.wireName)
        _revision.value++
    }

    val titleLanguage: TitleLanguage
        get() {
            val v = box.getString(K_TITLE_LANG)
            return TitleLanguage.entries.firstOrNull { it.wireName == v } ?: TitleLanguage.ROMAJI
        }

    val titleLanguageChosen: Boolean
        get() = box.containsKey(K_TITLE_LANG)

    fun setTitleLanguage(l: TitleLanguage) {
        if (titleLanguageChosen && l == titleLanguage) return
        box.put(K_TITLE_LANG, l.wireName)
        _revision.value++
    }

    fun seedTitleLanguage(l: TitleLanguage) {
        if (titleLanguageChosen) return
        setTitleLanguage(l)
    }
}
