/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/models/provider_setting_schema.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.models

/**
 * Setting control kinds returned by a JS provider's `getSettings()`.
 */
enum class ProviderSettingType(val wireValue: String) {
    BOOL("bool"),
    ENUM("enum"),
    MULTI_ENUM("multiEnum"),
    TEXT("text"),
    ;

    companion object {
        fun parse(raw: Any?): ProviderSettingType? =
            (raw as? String)?.let { value ->
                entries.firstOrNull { it.wireValue == value }
            }
    }
}

/**
 * Type-safe default value matching [ProviderSettingType] (replaces Dart's `Object?`).
 */
sealed interface ProviderSettingDefault {
    data class BoolValue(val value: Boolean) : ProviderSettingDefault
    data class EnumValue(val value: String) : ProviderSettingDefault
    data class MultiEnumValue(val values: List<String>) : ProviderSettingDefault
    data class TextValue(val value: String) : ProviderSettingDefault
}

data class ProviderSettingOption(
    val value: String,
    val label: String,
) {
    companion object {
        fun tryParse(raw: Any?): ProviderSettingOption? {
            if (raw !is Map<*, *>) return null
            val v = raw["value"] as? String ?: return null
            val l = raw["label"] as? String ?: return null
            return ProviderSettingOption(value = v, label = l)
        }
    }
}

/**
 * Exact Kotlin port of `lib/core/models/provider_setting_schema.dart`.
 *
 * Typed representation of one entry in a provider's `getSettings()` return value.
 * Acts as the trust boundary between loosely-typed JS and the settings UI.
 */
data class ProviderSettingSchema(
    val key: String,
    val label: String,
    val type: ProviderSettingType,
    /** Provider-supplied default coerced to the matching [ProviderSettingDefault] shape. */
    val defaultValue: ProviderSettingDefault,
    /** Empty for BOOL and TEXT; selectable options in display order for ENUM / MULTI_ENUM. */
    val options: List<ProviderSettingOption> = emptyList(),
) {
    companion object {
        /**
         * Tolerant parser. Returns `null` for any entry missing required fields
         * or whose default/options cannot safely round-trip.
         */
        fun tryParse(raw: Any?): ProviderSettingSchema? {
            if (raw !is Map<*, *>) return null
            val key = raw["key"] as? String
            val label = raw["label"] as? String
            val type = ProviderSettingType.parse(raw["type"])
            if (key.isNullOrEmpty() || label.isNullOrEmpty() || type == null) return null

            val rawOptions = raw["options"]
            val options = if (rawOptions is List<*>) {
                rawOptions.mapNotNull(ProviderSettingOption::tryParse)
            } else {
                emptyList()
            }

            val rawDefault = raw["default"]
            val defaultValue: ProviderSettingDefault = when (type) {
                ProviderSettingType.BOOL -> {
                    ProviderSettingDefault.BoolValue(rawDefault as? Boolean ?: false)
                }
                ProviderSettingType.ENUM -> {
                    if (options.isEmpty()) return null
                    val matched = if (rawDefault is String && options.any { it.value == rawDefault }) {
                        rawDefault
                    } else {
                        options.first().value
                    }
                    ProviderSettingDefault.EnumValue(matched)
                }
                ProviderSettingType.MULTI_ENUM -> {
                    if (options.isEmpty()) return null
                    val values = if (rawDefault is List<*>) {
                        rawDefault.filterIsInstance<String>().filter { v ->
                            options.any { it.value == v }
                        }
                    } else {
                        emptyList()
                    }
                    ProviderSettingDefault.MultiEnumValue(values)
                }
                ProviderSettingType.TEXT -> {
                    ProviderSettingDefault.TextValue(rawDefault as? String ?: "")
                }
            }

            return ProviderSettingSchema(
                key = key,
                label = label,
                type = type,
                defaultValue = defaultValue,
                options = options,
            )
        }

        /**
         * Parses the raw `getSettings()` return value into a list of valid entries.
         * Non-list inputs and malformed rows are skipped.
         */
        fun parseAll(raw: Any?): List<ProviderSettingSchema> {
            if (raw !is List<*>) return emptyList()
            return raw.mapNotNull(::tryParse)
        }
    }
}
