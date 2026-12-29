/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/reading/reader_prefs.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.reading

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.reading.manga_translation.MangaOnlineTranslationProvider
import com.example.core.reading.manga_translation.MangaTranslationEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persistent reader settings — the manga/novel analogue of `PlaybackPrefs`.
 * Backed by [SafeBox] `"reader_prefs"`.
 */
class ReaderPrefs {
    private val box: SafeBox
        get() = openBoxSafelyBlocking(BOX_NAME)

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun put(key: String, value: Any?) {
        box.put(key, value)
        _revision.value += 1
    }

    // ── Novel ───────────────────────────────────────────────────────────────

    /** Read-aloud voice: `""` = the phone's own, else a Piper voice id. */
    val novelVoice: String
        get() = box.getString("novelVoice") ?: ""

    fun setNovelVoice(id: String) = put("novelVoice", id)

    @Suppress("UNCHECKED_CAST")
    val novelPronunciations: Map<String, String>
        get() {
            val raw = box["novelPronunciations"] as? Map<*, *> ?: return emptyMap()
            return raw.entries
                .mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }
                .toMap()
        }

    fun setNovelPronunciations(value: Map<String, String>) =
        put("novelPronunciations", LinkedHashMap(value))

    /** Reader text size in logical sp/dp. */
    val fontSize: Double
        get() = (box["fontSize"] as? Number)?.toDouble() ?: 16.0

    fun setFontSize(value: Double) = put("fontSize", value)

    /** Line-height multiplier for reader body text. */
    val lineHeight: Double
        get() = (box["lineHeight"] as? Number)?.toDouble() ?: 1.6

    fun setLineHeight(value: Double) = put("lineHeight", value)

    /** Reader background/text theme: `'dark' | 'black' | 'sepia'`. */
    val theme: String
        get() = box.getString("theme") ?: "dark"

    fun setTheme(value: String) = put("theme", value)

    /** Horizontal side margin around reader text. */
    val marginWidth: Double
        get() = (box["marginWidth"] as? Number)?.toDouble() ?: 20.0

    fun setMarginWidth(value: Double) = put("marginWidth", value)

    // ── Manga ───────────────────────────────────────────────────────────────

    /**
     * Page reading direction: `'ltr' | 'rtl' | 'vertical'`. Kept working
     * untouched — [readingMode] migrates from this key.
     */
    val direction: String
        get() = box.getString("direction") ?: "ltr"

    fun setDirection(value: String) = put("direction", value)

    val paperPageTurn: Boolean
        get() = box["paperPageTurn"] == true

    fun setPaperPageTurn(value: Boolean) = put("paperPageTurn", value)

    /**
     * Reader background colour: `'black' | 'dark'`. Kept working untouched —
     * [mangaBackground] migrates from this key.
     */
    val background: String
        get() = box.getString("background") ?: "black"

    fun setBackground(value: String) = put("background", value)

    /** Floating manga page counter shown while scrolling or turning pages. */
    val showPageNumber: Boolean
        get() = (box["showPageNumber"] as? Boolean) ?: true

    fun setShowPageNumber(value: Boolean) = put("showPageNumber", value)

    /** Whether to keep the screen awake while reading. */
    val keepScreenOn: Boolean
        get() = (box["keepScreenOn"] as? Boolean) ?: true

    fun setKeepScreenOn(value: Boolean) = put("keepScreenOn", value)

    /** Hide status and navigation bars while reading. */
    val fullscreen: Boolean
        get() = (box["fullscreen"] as? Boolean) ?: true

    fun setFullscreen(value: Boolean) = put("fullscreen", value)

    /** Turn manga pages with hardware volume keys (opt-in only). */
    val volumeKeyPaging: Boolean
        get() = (box["volumeKeyPaging"] as? Boolean) ?: false

    fun setVolumeKeyPaging(value: Boolean) = put("volumeKeyPaging", value)

    /** Swap which volume key goes forward. */
    val invertVolumeKeys: Boolean
        get() = (box["invertVolumeKeys"] as? Boolean) ?: false

    fun setInvertVolumeKeys(value: Boolean) = put("invertVolumeKeys", value)

    /** Pull past chapter boundaries to navigate chapters. */
    val overscrollChapter: Boolean
        get() = (box["overscrollChapter"] as? Boolean) ?: true

    fun setOverscrollChapter(value: Boolean) = put("overscrollChapter", value)

    /** Extra space between letters. 0 is the font's own. */
    val letterSpacing: Double
        get() = (box["letterSpacing"] as? Number)?.toDouble() ?: 0.0

    fun setLetterSpacing(value: Double) = put("letterSpacing", value)

    /** Extra space between words. 0 is the font's own. */
    val wordSpacing: Double
        get() = (box["wordSpacing"] as? Number)?.toDouble() ?: 0.0

    fun setWordSpacing(value: Double) = put("wordSpacing", value)

    /** Auto-switch tall strip chapters to vertical mode when no override is set. */
    val autoWebtoon: Boolean
        get() = (box["autoWebtoon"] as? Boolean) ?: true

    fun setAutoWebtoon(value: Boolean) = put("autoWebtoon", value)

    /** Novel page background opacity, `0` (black) to `1` (theme color). */
    val novelBgOpacity: Double
        get() = (box["novelBgOpacity"] as? Number)?.toDouble() ?: 1.0

    fun setNovelBgOpacity(value: Double) = put("novelBgOpacity", value)

    /** Auto-scroll speed on a 1..10 feel scale. */
    val autoScrollSpeed: Double
        get() = (box["autoScrollSpeedScale"] as? Number)?.toDouble() ?: 3.0

    fun setAutoScrollSpeed(value: Double) = put("autoScrollSpeedScale", value)

    /** Keep a small floating play/pause button while auto-scroll is active. */
    val autoScrollButton: Boolean
        get() = (box["autoScrollButton"] as? Boolean) ?: true

    fun setAutoScrollButton(value: Boolean) = put("autoScrollButton", value)

    val autoScrollButtonX: Double
        get() = (box["autoScrollButtonX"] as? Number)?.toDouble() ?: 0.88

    val autoScrollButtonY: Double
        get() = (box["autoScrollButtonY"] as? Number)?.toDouble() ?: 0.74

    fun setAutoScrollButtonPos(x: Double, y: Double) {
        box.put("autoScrollButtonX", x)
        box.put("autoScrollButtonY", y)
        _revision.value += 1
    }

    /** Pages warmed into cache ahead of the current page (1..8, default 6). */
    val preloadCount: Int
        get() = ((box["preloadCount"] as? Number)?.toInt() ?: 6).coerceIn(1, 8)

    fun setPreloadCount(value: Int) = put("preloadCount", value.coerceIn(1, 8))

    /** Reading mode: `'ltr' | 'rtl' | 'vertical_paged' | 'webtoon'`. */
    val readingMode: String
        get() {
            val v = box.getString("readingMode")
            if (v != null) return v
            return when (direction) {
                "rtl" -> "rtl"
                "vertical" -> "webtoon"
                else -> "ltr"
            }
        }

    fun setReadingMode(value: String) = put("readingMode", value)

    // ── Tap zones ───────────────────────────────────────────────────────────

    fun tapZones(layoutId: String): TapZoneLayout =
        TapZoneLayout.fromJsonString(box.getString("tapZones_$layoutId"), layoutId)

    fun tapZonesForMode(readingMode: String): TapZoneLayout =
        tapZones(TapZoneLayout.idForReadingMode(readingMode))

    fun setTapZones(layout: TapZoneLayout) =
        put("tapZones_${layout.id}", layout.toJsonString())

    fun resetTapZones() {
        for (id in TapZoneLayout.IDS) {
            box.delete("tapZones_$id")
        }
        _revision.value += 1
    }

    /** Page fit: `'contain' | 'width' | 'height' | 'original' | 'smart'`. */
    val fitMode: String
        get() = box.getString("fitMode") ?: "contain"

    fun setFitMode(value: String) = put("fitMode", value)

    /** Manga background: `'black' | 'white' | 'gray' | 'system'`. */
    val mangaBackground: String
        get() {
            val v = box.getString("mangaBackground")
            if (v != null) return v
            return if (background == "black") "black" else "system"
        }

    fun setMangaBackground(value: String) = put("mangaBackground", value)

    val doublePageLandscape: Boolean
        get() = (box["doublePageLandscape"] as? Boolean) ?: false

    fun setDoublePageLandscape(value: Boolean) = put("doublePageLandscape", value)

    val cropBorders: Boolean
        get() = (box["cropBorders"] as? Boolean) ?: false

    fun setCropBorders(value: Boolean) = put("cropBorders", value)

    val webtoonPageGap: Double
        get() = (box["webtoonPageGap"] as? Number)?.toDouble() ?: 0.0

    fun setWebtoonPageGap(value: Double) = put("webtoonPageGap", value)

    /** Reading colour filter: `'none' | 'grayscale' | 'invert' | 'sepia'`. */
    val colorFilter: String
        get() = box.getString("colorFilter") ?: "none"

    fun setColorFilter(value: String) = put("colorFilter", value)

    val customColorFilter: Boolean
        get() = (box["customColorFilter"] as? Boolean) ?: false

    fun setCustomColorFilter(value: Boolean) = put("customColorFilter", value)

    val customFilterColor: Int
        get() = (box["customFilterColor"] as? Number)?.toInt() ?: 0xFFFFBA55.toInt()

    fun setCustomFilterColor(value: Int) = put("customFilterColor", value)

    val customFilterBlend: String
        get() = box.getString("customFilterBlend") ?: "multiply"

    fun setCustomFilterBlend(value: String) = put("customFilterBlend", value)

    // ── Manga page translation ──────────────────────────────────────────────

    val mangaTranslationSourceLanguage: String
        get() = box.getString("mangaTranslationSourceLanguage") ?: "ja"

    fun setMangaTranslationSourceLanguage(value: String) =
        put("mangaTranslationSourceLanguage", value)

    val mangaTranslationTargetLanguage: String
        get() = box.getString("mangaTranslationTargetLanguage") ?: "en"

    fun setMangaTranslationTargetLanguage(value: String) =
        put("mangaTranslationTargetLanguage", value)

    val mangaTranslationEngine: MangaTranslationEngine
        get() = MangaTranslationEngine.fromWire(box.getString("mangaTranslationEngine"))

    fun setMangaTranslationEngine(value: MangaTranslationEngine) =
        put("mangaTranslationEngine", value.wireName)

    val mangaTranslationFontSize: Double
        get() = (
            (box["mangaTranslationFontSize"] as? Number)?.toDouble()
                ?: DEFAULT_MANGA_TRANSLATION_FONT_SIZE
            ).coerceIn(8.0, 32.0)

    fun setMangaTranslationFontSize(value: Double) =
        put("mangaTranslationFontSize", value.coerceIn(8.0, 32.0))

    val mangaTranslationTextColor: Color
        get() {
            val raw = (box["mangaTranslationTextColor"] as? Number)?.toInt()
                ?: DEFAULT_MANGA_TRANSLATION_TEXT_COLOR.toArgb()
            return Color(raw)
        }

    fun setMangaTranslationTextColor(value: Color) =
        put("mangaTranslationTextColor", value.toArgb())

    val mangaTranslationBackgroundColor: Color
        get() {
            val raw = (box["mangaTranslationBackgroundColor"] as? Number)?.toInt()
                ?: DEFAULT_MANGA_TRANSLATION_BACKGROUND_COLOR.toArgb()
            return Color(raw)
        }

    fun setMangaTranslationBackgroundColor(value: Color) =
        put("mangaTranslationBackgroundColor", value.toArgb())

    val mangaTranslationBackgroundOpacity: Double
        get() = (
            (box["mangaTranslationBackgroundOpacity"] as? Number)?.toDouble()
                ?: DEFAULT_MANGA_TRANSLATION_BACKGROUND_OPACITY
            ).coerceIn(0.0, 1.0)

    fun setMangaTranslationBackgroundOpacity(value: Double) =
        put("mangaTranslationBackgroundOpacity", value.coerceIn(0.0, 1.0))

    val mangaOnlineTranslationProvider: MangaOnlineTranslationProvider
        get() = MangaOnlineTranslationProvider.fromWire(
            box.getString("mangaOnlineTranslationProvider"),
        )

    fun setMangaOnlineTranslationProvider(value: MangaOnlineTranslationProvider) =
        put("mangaOnlineTranslationProvider", value.wireName)

    // ── Shared comfort (both readers) ──────────────────────────────────────

    /** Screen brightness override, `0..1`, or `-1` for system default. */
    val brightness: Double
        get() = ((box["brightness"] as? Number)?.toDouble() ?: -1.0).coerceIn(-1.0, 1.0)

    fun setBrightness(value: Double) = put("brightness", value.coerceIn(-1.0, 1.0))

    /** Orientation lock while reading: `'system' | 'portrait' | 'landscape'`. */
    val orientation: String
        get() = box.getString("orientation") ?: "system"

    fun setOrientation(value: String) = put("orientation", value)

    // ── Novel (typography) ─────────────────────────────────────────────────

    /** Body font family: `'inter' | 'serif' | 'system'`. */
    val fontFamily: String
        get() = box.getString("fontFamily") ?: "inter"

    fun setFontFamily(value: String) = put("fontFamily", value)

    val textAlignJustify: Boolean
        get() = (box["textAlignJustify"] as? Boolean) ?: false

    fun setTextAlignJustify(value: Boolean) = put("textAlignJustify", value)

    val paragraphSpacing: Double
        get() = (box["paragraphSpacing"] as? Number)?.toDouble() ?: 8.0

    fun setParagraphSpacing(value: Double) = put("paragraphSpacing", value)

    val novelPaginated: Boolean
        get() = (box["novelPaginated"] as? Boolean) ?: false

    fun setNovelPaginated(value: Boolean) = put("novelPaginated", value)

    val novelPaperPageTurn: Boolean
        get() = (box["novelPaperPageTurn"] as? Boolean) ?: true

    fun setNovelPaperPageTurn(value: Boolean) = put("novelPaperPageTurn", value)

    /** Novel text direction: `'auto' | 'ltr' | 'rtl'`. */
    val textDirection: String
        get() = box.getString("textDirection") ?: "auto"

    fun setTextDirection(value: String) = put("textDirection", value)

    companion object {
        const val BOX_NAME = "reader_prefs"
        const val DEFAULT_MANGA_TRANSLATION_FONT_SIZE = 14.0
        val DEFAULT_MANGA_TRANSLATION_TEXT_COLOR = Color(0xFFFFFFFF)
        val DEFAULT_MANGA_TRANSLATION_BACKGROUND_COLOR = Color(0xFF000000)
        const val DEFAULT_MANGA_TRANSLATION_BACKGROUND_OPACITY = 1.0

        suspend fun init() {
            if (!isBoxOpen(BOX_NAME)) {
                openBoxSafely(BOX_NAME)
            }
        }
    }
}
