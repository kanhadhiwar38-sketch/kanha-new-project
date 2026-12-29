/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/link_patience.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * CoroutineContext element mirroring Dart's `patientLinksKey` Zone key.
 *
 * The playback resolver sets `patient = true` while asking a source the viewer
 * picked by hand, so CloudStream knows it may keep waiting on a slow link hunt
 * (~30s) instead of reporting "no links" after the short native wait.
 */
class PatientLinksElement(
    val patient: Boolean = true,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<PatientLinksElement>
}

/** Run [block] with [PatientLinksElement] enabled on the coroutine context. */
suspend fun <T> withPatientLinks(
    patient: Boolean = true,
    block: suspend () -> T,
): T = withContext(PatientLinksElement(patient)) {
    block()
}

/** Whether the current coroutine context requested patient link resolution. */
suspend fun isPatientLinks(): Boolean =
    coroutineContext[PatientLinksElement]?.patient == true
