/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/features/home/phone_voice_search_sheet.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.home

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.core.locale.appStrings
import com.example.core.theme.AppColors
import com.example.core.ui.PerformancePrefs
import kotlinx.coroutines.delay
import kotlin.math.abs

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Native Android voice-search bottom sheet powered by [SpeechRecognizer] and
 * runtime `RECORD_AUDIO` permission request.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneVoiceSearchSheet(
    gifUrl: String?,
    onResult: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        PhoneVoiceSearchContent(
            gifUrl = gifUrl,
            onResult = onResult,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun PhoneVoiceSearchContent(
    gifUrl: String?,
    onResult: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val l10n = appStrings()
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val reduceMotion = PerformancePrefs.enabled

    var session by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf(false) }
    var requestingPermission by remember { mutableStateOf(false) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var voiceState by remember { mutableStateOf("starting") } // starting, listening, processing
    var errorCode by remember { mutableStateOf<String?>(null) }
    var transcript by remember { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }

    val recognizerHolder = remember { arrayOfNulls<SpeechRecognizer>(1) }

    fun cancelRecognizer() {
        runCatching {
            recognizerHolder[0]?.cancel()
            recognizerHolder[0]?.destroy()
        }
        recognizerHolder[0] = null
        active = false
    }

    fun startSpeechRecognition(sessionId: Int) {
        if (closing || sessionId != session) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            errorCode = "voice_failed"
            active = false
            return
        }
        cancelRecognizer()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        recognizerHolder[0] = recognizer
        active = true
        voiceState = "starting"

        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (closing || sessionId != session) return
                    voiceState = "listening"
                    level = 0f
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    if (closing || sessionId != session || voiceState != "listening") return
                    // Normalize Android SpeechRecognizer RMS dB (-2..10 dB typical) into 0..1
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    level = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    if (closing || sessionId != session) return
                    voiceState = "processing"
                    level = 0f
                }

                override fun onError(error: Int) {
                    if (closing || sessionId != session) return
                    cancelRecognizer()
                    errorCode = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "voice_speech_permission"
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "voice_no_match"
                        else -> "voice_failed"
                    }
                    permanentlyDenied = errorCode == "voice_speech_permission"
                    level = 0f
                }

                override fun onResults(results: Bundle?) {
                    if (closing || sessionId != session) return
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val query = matches?.firstOrNull()?.trim()
                    cancelRecognizer()
                    closing = true
                    onResult(query?.takeIf { it.isNotEmpty() })
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (closing || sessionId != session) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!partial.isNullOrEmpty() && partial != transcript) {
                        transcript = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            },
        )

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { recognizer.startListening(intent) }.onFailure {
            cancelRecognizer()
            errorCode = "voice_failed"
            level = 0f
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        requestingPermission = false
        if (closing) return@rememberLauncherForActivityResult
        if (granted) {
            startSpeechRecognition(session)
        } else {
            val activity = context.findActivity()
            val canAskAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.RECORD_AUDIO,
            )
            errorCode = "voice_permission"
            permanentlyDenied = !canAskAgain
            level = 0f
        }
    }

    fun listen() {
        if (active || requestingPermission || closing) return
        val nextSession = session + 1
        session = nextSession
        voiceState = "starting"
        errorCode = null
        transcript = ""
        permanentlyDenied = false
        level = 0f

        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAudio) {
            requestingPermission = true
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            startSpeechRecognition(nextSession)
        }
    }

    // Start listening when sheet opens
    LaunchedEffect(Unit) {
        listen()
    }

    // 35s deadline matches upstream PhoneVoiceSearchSheet
    LaunchedEffect(session, active) {
        if (!active) return@LaunchedEffect
        val boundSession = session
        delay(35_000L)
        if (!closing && active && session == boundSession) {
            session = boundSession + 1
            cancelRecognizer()
            level = 0f
            errorCode = "voice_failed"
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (!requestingPermission &&
                (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP)
            ) {
                if (!closing) {
                    closing = true
                    cancelRecognizer()
                    onDismiss()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            closing = true
            cancelRecognizer()
        }
    }

    val processing = voiceState == "processing" && errorCode == null
    val hearing = active && voiceState == "listening" && errorCode == null
    val statusText = when (errorCode) {
        "voice_permission" -> l10n.voiceSearchPermission
        "voice_speech_permission" -> l10n.voiceSearchSpeechPermission
        "voice_no_match" -> l10n.voiceSearchNoMatch
        null -> when {
            processing -> l10n.voiceSearchProcessing
            voiceState == "starting" -> l10n.voiceSearchPreparing
            else -> l10n.voiceSearchListening
        }
        else -> l10n.voiceSearchFailed
    }

    val artScale by animateFloatAsState(
        targetValue = if (hearing && !reduceMotion) 1f + level * 0.025f else 1f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 100),
        label = "voice_art_scale",
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
    ) {
        Text(
            text = l10n.voiceSearch,
            style = typography.titleLarge,
            color = colors.onSurface,
        )
        Spacer(modifier = Modifier.height(24.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(152.dp)
                .clearAndSetSemantics { },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(artScale)
                    .testTag("voice_search_art"),
            ) {
                if (!gifUrl.isNullOrEmpty()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(gifUrl)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        error = {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = AppColors.accent,
                                modifier = Modifier.size(64.dp),
                            )
                        },
                        modifier = Modifier.size(152.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = AppColors.accent,
                        modifier = Modifier.size(64.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(28.dp)
                .clearAndSetSemantics { },
        ) {
            if (processing) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = colors.primary,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(7) { i ->
                        val strength = 1f - abs(i - 3) * 0.18f
                        val barH by animateDpAsState(
                            targetValue = (4f + if (reduceMotion) 0f else level * 24f * strength).dp,
                            animationSpec = tween(durationMillis = if (reduceMotion) 0 else 100),
                            label = "voice_bar_$i",
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .width(4.dp)
                                .height(barH)
                                .background(colors.primary, RoundedCornerShape(4.dp)),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = statusText,
            style = typography.titleMedium,
            textAlign = TextAlign.Center,
            color = colors.onSurface,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = when {
                transcript.isNotEmpty() -> transcript
                errorCode == null -> l10n.speakTheTitle
                else -> l10n.voiceSearchTypingAvailable
            },
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            style = if (transcript.isNotEmpty()) {
                typography.bodyLarge.copy(color = colors.onSurface)
            } else {
                typography.bodyMedium.copy(color = colors.onSurfaceVariant)
            },
        )
        Spacer(modifier = Modifier.height(24.dp))

        if (errorCode != null) {
            Button(
                onClick = {
                    if (permanentlyDenied) {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                    } else {
                        listen()
                    }
                },
                modifier = Modifier.testTag("voice_search_retry_button"),
            ) {
                Icon(
                    imageVector = if (permanentlyDenied) Icons.Outlined.Settings else Icons.Rounded.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (permanentlyDenied) l10n.settingsTitle else l10n.tryAgain)
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        TextButton(
            onClick = {
                if (!closing) {
                    closing = true
                    cancelRecognizer()
                    onDismiss()
                }
            },
            modifier = Modifier.testTag("voice_search_cancel_button"),
        ) {
            Text(l10n.cancel)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = l10n.voiceSearchServiceNotice,
            style = typography.bodySmall.copy(color = colors.onSurfaceVariant),
            textAlign = TextAlign.Center,
        )
    }
}
