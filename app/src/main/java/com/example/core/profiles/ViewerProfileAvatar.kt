/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/profiles/viewer_profile_avatar.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.profiles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage

val viewerProfileAvatarIcons: List<ImageVector> = listOf(
    Icons.Rounded.Person,
    Icons.Rounded.Face,
    Icons.Rounded.ChildCare,
    Icons.Rounded.Pets,
    Icons.Rounded.RocketLaunch,
    Icons.Rounded.Star,
    Icons.Rounded.SportsEsports,
    Icons.Rounded.Palette,
    Icons.Rounded.MusicNote,
    Icons.Rounded.Favorite,
    Icons.Rounded.Movie,
    Icons.Rounded.Book,
)

/**
 * Flat neutral fill behind every avatar glyph/photo. Fixed, not tied to
 * Material You tones, so the border ring always reads against it.
 */
val viewerProfileAvatarFill: Color = Color(0xFF23262B)

fun viewerProfileAvatarIcon(avatar: Int): ImageVector =
    viewerProfileAvatarIcons[avatar.coerceIn(0, viewerProfileAvatarIcons.lastIndex)]

fun viewerProfileAvatarColor(@Suppress("UNUSED_PARAMETER") avatar: Int): Color =
    viewerProfileAvatarFill

fun viewerProfileHeroTag(profileId: String): String = "viewer-profile-$profileId"

/**
 * Use a profile's own photo first; the account photo is only the default
 * profile's fallback. A missing URL lets [ProfileAvatarFace] show its icon.
 */
fun profilePhotoForFace(
    profile: ViewerProfile,
    accountPhotoUrl: String?,
): String? {
    val profilePhoto = profile.photoUrl
    if (!profilePhoto.isNullOrEmpty()) return profilePhoto
    return if (profile.isDefault) accountPhotoUrl else null
}

/**
 * Icon or account photo. Photos are circular by default; the launch picker
 * can opt into rounded-square shapes (`lib/core/profiles/viewer_profile_avatar.dart`).
 */
@Composable
fun ProfileAvatarFace(
    profile: ViewerProfile,
    iconSize: Dp,
    photoDiameter: Dp,
    modifier: Modifier = Modifier,
    photoUrl: String? = null,
    photoShape: Shape? = null,
    klipyGifService: KlipyGifService? = null,
    fallback: (@Composable () -> Unit)? = null,
) {
    val iconContent: @Composable () -> Unit = fallback ?: {
        Icon(
            imageVector = viewerProfileAvatarIcon(profile.avatar),
            contentDescription = profile.name,
            modifier = Modifier.size(iconSize),
            tint = Color.White,
        )
    }

    val url = photoUrl
    if (url.isNullOrEmpty()) {
        iconContent()
        return
    }

    val resolvedUrl: String? by produceState<String?>(initialValue = if (isKlipyAvatarReference(url)) null else url, url, klipyGifService) {
        value = if (isKlipyAvatarReference(url)) {
            val slug = klipyAvatarSlug(url)
            if (slug == null) null else (klipyGifService ?: KlipyGifService.shared).avatarUrlForSlug(slug)
        } else {
            url
        }
    }

    val finalUrl = resolvedUrl
    if (finalUrl == null) {
        iconContent()
        return
    }

    Box(
        modifier = modifier.size(photoDiameter),
        contentAlignment = Alignment.Center,
    ) {
        iconContent()
        AsyncImage(
            model = finalUrl,
            contentDescription = profile.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(photoShape ?: CircleShape),
        )
    }
}

/**
 * Avatar a newly created profile starts with: spread across the icon set
 * by creation order so siblings never all look identical.
 */
fun defaultAvatarForNewProfile(existingCount: Int): Int =
    existingCount % viewerProfileAvatarIcons.size
