/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/ui/team_section.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/** A person on the Contributors page. */
data class TeamMember(
    val name: String,
    val role: String,
    val link: String,
    val github: String? = null,
    val avatarUrl: String? = null,
) {
    val avatar: String
        get() = avatarUrl ?: if (github != null) "https://github.com/$github.png?size=200" else ""
}

val K_CORE_TEAM: List<TeamMember> = listOf(
    TeamMember(
        name = "Spyou",
        role = "Lead Developer",
        github = "spyou",
        link = "https://github.com/spyou",
    ),
    TeamMember(
        name = "NeighborhoodNerd",
        role = "Contributor",
        github = "neighborhoodnerd",
        link = "https://github.com/NeighborhoodNerd",
    ),
    TeamMember(
        name = "Ombryal",
        role = "Discord Head Admin · Contributor",
        github = "ombryal",
        link = "https://github.com/Ombryal",
    ),
)

val K_FIXED_COMMUNITY: List<TeamMember> = listOf(
    TeamMember(
        name = "Riyoc",
        role = "New logo creator",
        link = "https://discord.com/users/1443370547877646447",
    ),
)

val K_EXCLUDED_FROM_COMMUNITY: Set<String> = setOf(
    "spyou",
    "ombryal",
    "neighborhoodnerd",
    "chatgptkrylor",
)

fun parseCommunityJson(rawJson: String): List<TeamMember> = runCatching {
    val arr = JSONArray(rawJson)
    val out = ArrayList<TeamMember>()
    for (i in 0 until arr.length()) {
        val e = arr.optJSONObject(i) ?: continue
        val login = e.optString("login", "")
        if (login.isEmpty()) continue
        val type = e.optString("type", "")
        if (type == "Bot" || login.lowercase().endsWith("[bot]")) continue
        if (login.lowercase() in K_EXCLUDED_FROM_COMMUNITY) continue
        val avatar = e.optString("avatar_url", "")
        val htmlUrl = e.optString("html_url", "").ifEmpty { "https://github.com/$login" }
        out.add(
            TeamMember(
                name = login,
                role = "Contributor",
                github = login,
                link = htmlUrl,
                avatarUrl = avatar.ifEmpty { null },
            ),
        )
    }
    out
}.getOrDefault(emptyList())

suspend fun fetchCommunity(): List<TeamMember> = withContext(Dispatchers.IO) {
    runCatching {
        val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url("https://api.github.com/repos/Spyou/Zangetsu/contributors?per_page=100&anon=0")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use emptyList()
            val body = resp.body?.string() ?: return@use emptyList()
            parseCommunityJson(body)
        }
    }.getOrDefault(emptyList())
}

@Composable
fun TeamAvatar(
    url: String,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
) {
    val fallback: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                fontFamily = AppText.resolvedFontFamily,
                color = AppColors.textSecondary,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.4f).sp,
            )
        }
    }

    if (url.isEmpty()) {
        Box(modifier = modifier) { fallback() }
        return
    }

    Box(modifier = modifier.size(size).clip(CircleShape)) {
        SizedCachedImage(
            imageUrl = url,
            contentDescription = name,
            width = size,
            height = size,
            contentScale = ContentScale.Crop,
            fadeInDurationMs = 180,
            placeholder = fallback,
            error = fallback,
        )
    }
}
