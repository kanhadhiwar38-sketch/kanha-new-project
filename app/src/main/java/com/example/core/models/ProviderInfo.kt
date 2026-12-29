/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/provider_info.dart & provider_info.g.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

import com.squareup.moshi.JsonClass

/**
 * Exact Kotlin port of `ProviderType` from `lib/core/models/provider_info.dart`.
 *
 * Content kind a provider serves. `anime`/`movie` are video types;
 * `manga`/`novel` are reading types (`ContentMode`).
 */
enum class ProviderType(val wireValue: String) {
    ANIME("anime"),
    MOVIE("movie"),
    MANGA("manga"),
    NOVEL("novel"),
    ;

    companion object {
        fun fromWire(value: String?): ProviderType =
            entries.firstOrNull { it.wireValue == value }
                ?: throw IllegalArgumentException("Unknown ProviderType: $value")
    }
}

/**
 * Exact Kotlin port of `ProviderInfo` from `lib/core/models/provider_info.dart`
 * & `provider_info.g.dart`.
 */
@JsonClass(generateAdapter = true)
data class ProviderInfo(
    val name: String,
    val lang: String,
    val baseUrl: String,
    val logo: String? = null,
    val type: ProviderType,
    val version: String? = null,
) {
    /** Wire-compatible JSON map matching `provider_info.g.dart` `_$ProviderInfoToJson`. */
    fun toJson(): Map<String, Any?> = linkedMapOf(
        "name" to name,
        "lang" to lang,
        "baseUrl" to baseUrl,
        "logo" to logo,
        "type" to type.wireValue,
        "version" to version,
    )

    companion object {
        /** Wire-compatible parser matching `provider_info.g.dart` `_$ProviderInfoFromJson`. */
        fun fromJson(json: Map<String, Any?>): ProviderInfo = ProviderInfo(
            name = json["name"] as String,
            lang = json["lang"] as String,
            baseUrl = json["baseUrl"] as String,
            logo = json["logo"] as? String,
            type = ProviderType.fromWire(json["type"] as? String),
            version = json["version"] as? String,
        )
    }
}
