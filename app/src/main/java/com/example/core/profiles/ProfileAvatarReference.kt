/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/profile_avatar_reference.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

const val KLIPY_AVATAR_PREFIX: String = "klipy:"

private val KLIPY_AVATAR_HOSTS: Set<String> = setOf(
    "static.klipy.com",
    "static1.klipy.com",
    "static2.klipy.com",
)

private val KLIPY_SLUG_REGEX = Regex("^[A-Za-z0-9]+(?:-+[A-Za-z0-9]+)*$")

fun isKlipyAvatarReference(value: String?): Boolean =
    value?.startsWith(KLIPY_AVATAR_PREFIX) == true

fun isKlipyAvatarMediaUrl(value: String?): Boolean {
    val uri = value?.toHttpUrlOrNull() ?: return false
    return uri.isHttps && uri.host in KLIPY_AVATAR_HOSTS
}

fun klipyAvatarSlug(value: String?): String? {
    if (!isKlipyAvatarReference(value)) return null
    val slug = value!!.substring(KLIPY_AVATAR_PREFIX.length)
    return if (KLIPY_SLUG_REGEX.matches(slug)) slug else null
}

fun klipyAvatarReference(slug: String): String = "$KLIPY_AVATAR_PREFIX$slug"
