/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: pair_tv_screen.dart, tv_pair_screen.dart,
 * send_trackers_to_tv_screen.dart, and tv_tracker_connect_screen.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.features.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.anilist.AniListService
import com.example.core.di.sl
import com.example.core.locale.appStrings
import com.example.core.share.PairLink
import com.example.core.theme.AppColors
import com.example.core.theme.AppText
import com.example.core.tracker.MalService
import com.example.core.tracker.SimklService
import com.example.core.tracker.Tracker
import com.example.core.tracker.relay.TrackerBlob
import com.example.core.tracker.relay.TrackerRelay
import com.example.core.tracker.relay.TrackerRelayCrypto
import com.example.core.tv.TvBackHeader
import com.example.core.tv.TvFocusVariant
import com.example.core.tv.TvFocusable
import com.example.core.ui.FloatingGlassHeaderBar
import com.example.core.ui.GlobalMessenger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class PairPhonePhase { ENTER, CONFIRM, DONE }
private enum class TvPairPhase { LOADING, READY, EXPIRED, SIGNING_IN, ERROR }

/**
 * Phone-side TV approval screen.
 */
@Composable
fun PairTvScreen(
    initialCode: String? = null,
    nonce: String? = null,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    val svc = remember { if (sl.isRegistered<TvPairingService>()) sl<TvPairingService>() else null }
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }
    val authState by cubit?.state?.collectAsState() ?: remember { mutableStateOf(AuthState()) }

    var code by remember { mutableStateOf(initialCode.orEmpty()) }
    var phase by remember { mutableStateOf(PairPhonePhase.ENTER) }
    var deviceName by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun lookup() {
        val clean = code.trim()
        if (clean.length < 6) {
            error = l10n.enterTheCodeShownOnTV
            return
        }
        val service = svc ?: return
        busy = true
        error = null
        scope.launch {
            val name = service.lookup(clean)
            busy = false
            if (name == null) {
                error = l10n.codeNotFoundExpired
            } else {
                deviceName = name
                phase = PairPhonePhase.CONFIRM
            }
        }
    }

    fun approve() {
        val service = svc ?: return
        busy = true
        error = null
        val blob = runCatching {
            val n = nonce?.takeIf { it.isNotEmpty() } ?: return@runCatching null
            if (!sl.isRegistered<TrackerRelay>()) return@runCatching null
            val packed = sl<TrackerRelay>().pack()
            if (packed.trackers.isEmpty()) null else TrackerRelayCrypto.encrypt(packed.encode(), n)
        }.getOrNull()
        scope.launch {
            val ok = runCatching { service.approve(code.trim(), trackerBlob = blob) }.getOrDefault(false)
            busy = false
            if (ok) {
                phase = PairPhonePhase.DONE
            } else {
                error = l10n.approvalFailed
            }
        }
    }

    LaunchedEffect(initialCode) {
        if ((initialCode ?: "").trim().length >= 6) lookup()
    }

    Scaffold(
        containerColor = AppColors.bg,
        topBar = { FloatingGlassHeaderBar(title = l10n.pairATV, showBack = true, onBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            if (!authState.isLoggedIn) {
                Box(modifier = Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = l10n.signInToYourAccountFirstNthenPairYourTV,
                        textAlign = TextAlign.Center,
                        style = AppText.body.copy(color = AppColors.textSecondary),
                    )
                }
            } else {
                when (phase) {
                    PairPhonePhase.ENTER -> {
                        Text(l10n.enterTheCodeFromYourTV, style = AppText.largeTitle)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            l10n.openZangetsuOnYourTVAndSignInWithYourPhoneToSeeIt,
                            style = AppText.body,
                        )
                        Spacer(Modifier.height(28.dp))
                        OutlinedTextField(
                            value = code,
                            onValueChange = { if (it.length <= 9) code = it.uppercase() },
                            placeholder = { Text(l10n.abcd2345) },
                            singleLine = true,
                            textStyle = AppText.title.copy(letterSpacing = 6.sp),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { lookup() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pair_tv_code_input"),
                        )
                        if (!error.isNullOrEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(error!!, style = AppText.caption.copy(color = Color.Red))
                        }
                        Spacer(Modifier.height(24.dp))
                        PairPrimaryButton(
                            label = l10n.continueLabel,
                            busy = busy,
                            testTag = "pair_tv_continue_button",
                            onClick = ::lookup,
                        )
                    }
                    PairPhonePhase.CONFIRM -> {
                        Icon(
                            imageVector = Icons.Rounded.Tv,
                            contentDescription = null,
                            tint = AppColors.accent,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = l10n.signInOnDevice(deviceName ?: l10n.thisTV),
                            style = AppText.largeTitle,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = l10n.thisTVWillSignIntoYourAccountYouCanSignItOutLater,
                            style = AppText.body,
                        )
                        if (!nonce.isNullOrEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    tint = AppColors.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = l10n.alsoSendTrackers,
                                    style = AppText.caption.copy(color = AppColors.textSecondary),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (!error.isNullOrEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(error!!, style = AppText.caption.copy(color = Color.Red))
                        }
                        Spacer(Modifier.height(24.dp))
                        PairPrimaryButton(
                            label = l10n.approve,
                            busy = busy,
                            testTag = "pair_tv_approve_button",
                            onClick = ::approve,
                        )
                    }
                    PairPhonePhase.DONE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF4CAF50),
                                modifier = Modifier.size(56.dp),
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(l10n.yourTVIsSignedIn, style = AppText.largeTitle)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = l10n.itShouldSwitchToYourAccountInAMoment,
                                textAlign = TextAlign.Center,
                                style = AppText.body,
                            )
                            Spacer(Modifier.height(24.dp))
                            PairPrimaryButton(
                                label = l10n.done,
                                busy = false,
                                testTag = "pair_tv_done_button",
                                onClick = onBack,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * TV-side sign-in QR + code screen.
 */
@Composable
fun TvPairScreen(
    onBack: () -> Unit,
    onPaired: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    val svc = remember { if (sl.isRegistered<TvPairingService>()) sl<TvPairingService>() else null }
    val cubit = remember { if (sl.isRegistered<AuthCubit>()) sl<AuthCubit>() else null }

    var phase by remember { mutableStateOf(TvPairPhase.LOADING) }
    var code by remember { mutableStateOf<String?>(null) }
    var tvSecret by remember { mutableStateOf<String?>(null) }
    var nonce by remember { mutableStateOf<String?>(null) }
    var errMsg by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }

    fun trackerLabel(id: String): String = when (id) {
        "anilist" -> l10n.anilist
        "mal" -> l10n.myAnimeList
        "simkl" -> l10n.simkl
        else -> id
    }

    LaunchedEffect(attempt) {
        val service = svc ?: return@LaunchedEffect
        phase = TvPairPhase.LOADING
        errMsg = null
        val start = try {
            service.startPairing("Android TV")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            phase = TvPairPhase.ERROR
            errMsg = l10n.couldntStartPairing
            return@LaunchedEffect
        }
        code = start.code
        tvSecret = start.tvSecret
        nonce = start.nonce
        phase = TvPairPhase.READY
        val startedMs = System.currentTimeMillis()
        while (isActive) {
            delay(2_000L)
            if (System.currentTimeMillis() - startedMs > 5 * 60 * 1000L) {
                phase = TvPairPhase.EXPIRED
                break
            }
            val pollRes = try {
                service.poll(start.code, start.tvSecret)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                continue
            }
            when (pollRes) {
                PairPoll.Pending -> continue
                PairPoll.Expired -> {
                    phase = TvPairPhase.EXPIRED
                    break
                }
                is PairPoll.Approved -> {
                    phase = TvPairPhase.SIGNING_IN
                    val secret = pollRes.appSecret
                    if (secret.isNullOrEmpty()) {
                        phase = TvPairPhase.ERROR
                        errMsg = "Missing sign-in secret"
                        break
                    }
                    val signInErr = service.completeSignIn(secret)
                    if (signInErr == null) {
                        cubit?.adoptCurrentSession()
                        val blob = pollRes.trackerBlob
                        val n = nonce
                        if (!blob.isNullOrEmpty() && !n.isNullOrEmpty() && sl.isRegistered<TrackerRelay>()) {
                            runCatching {
                                val json = TrackerRelayCrypto.decrypt(blob, n)
                                val applied = sl<TrackerRelay>().unpack(TrackerBlob.decode(json))
                                if (applied.isNotEmpty()) {
                                    GlobalMessenger.showGlobalSnack(
                                        "Trackers synced: ${applied.joinToString(", ") { trackerLabel(it) }}",
                                    )
                                }
                            }
                        }
                        onPaired()
                    } else {
                        phase = TvPairPhase.ERROR
                        errMsg = signInErr
                    }
                    break
                }
            }
        }
    }

    Scaffold(containerColor = AppColors.bg) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TvBackHeader(onBack = onBack)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                when (phase) {
                    TvPairPhase.LOADING -> {
                        CircularProgressIndicator(color = AppColors.accent)
                    }
                    TvPairPhase.EXPIRED, TvPairPhase.ERROR -> {
                        val expired = phase == TvPairPhase.EXPIRED
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (expired) l10n.codeExpired else l10n.somethingWentWrong,
                                style = AppText.title,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (expired) {
                                    l10n.pairingCodeTimedOut
                                } else {
                                    errMsg ?: l10n.couldntStartPairing
                                },
                                textAlign = TextAlign.Center,
                                style = AppText.body.copy(color = AppColors.textSecondary),
                                modifier = Modifier.padding(horizontal = 60.dp),
                            )
                            Spacer(Modifier.height(28.dp))
                            TvFocusable(
                                autofocus = true,
                                variant = TvFocusVariant.PILL,
                                semanticLabel = l10n.getANewCode,
                                onTap = { attempt++ },
                                modifier = Modifier.testTag("tv_pair_retry_button"),
                            ) { focused ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (focused) Color.White else AppColors.accent)
                                        .padding(horizontal = 28.dp, vertical = 14.dp),
                                ) {
                                    Text(
                                        text = l10n.getANewCode,
                                        style = AppText.headline.copy(
                                            color = if (focused) Color.Black else Color.White,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    TvPairPhase.READY, TvPairPhase.SIGNING_IN -> {
                        val c = code.orEmpty()
                        val spaced = if (c.length == 8) "${c.substring(0, 4)} ${c.substring(4)}" else c
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White)
                                    .padding(16.dp),
                            ) {
                                QrCodeImage(
                                    data = PairLink.deepLink(code = c, nonce = nonce),
                                    contentDescription = l10n.signInWithYourPhone,
                                    modifier = Modifier.size(220.dp),
                                )
                            }
                            Spacer(Modifier.width(52.dp))
                            Column(modifier = Modifier.width(500.dp)) {
                                Text(l10n.signInWithYourPhone, style = AppText.title)
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = l10n.onTheZangetsuAppOnYourPhoneOpenNPairATVAndEnterThisCodeOrScanTheQR,
                                    style = AppText.body.copy(color = AppColors.textSecondary, lineHeight = 22.sp),
                                )
                                Spacer(Modifier.height(30.dp))
                                Text(
                                    text = l10n.code,
                                    style = AppText.caption.copy(
                                        letterSpacing = 3.sp,
                                        color = AppColors.textTertiary,
                                    ),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = spaced,
                                    style = AppText.title.copy(
                                        fontSize = 46.sp,
                                        letterSpacing = 8.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                    ),
                                )
                                Spacer(Modifier.height(14.dp))
                                if (phase == TvPairPhase.SIGNING_IN) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = AppColors.accent,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(l10n.signingIn, style = AppText.body)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Phone: choose connected trackers to encrypt & relay to TV.
 */
@Composable
fun SendTrackersToTvScreen(
    code: String?,
    nonce: String?,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    val rows = remember {
        buildList<Pair<String, Tracker>> {
            if (sl.isRegistered<AniListService>()) add("anilist" to sl<AniListService>())
            if (sl.isRegistered<MalService>()) add("mal" to sl<MalService>())
            if (sl.isRegistered<SimklService>()) add("simkl" to sl<SimklService>())
        }
    }
    val selected = remember {
        mutableStateListOf<String>().apply {
            rows.filter { it.second.isConnected }.forEach { add(it.first) }
        }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun labelFor(id: String): String = when (id) {
        "anilist" -> l10n.anilist
        "mal" -> l10n.myAnimeList
        else -> l10n.simkl
    }

    Scaffold(
        containerColor = AppColors.bg,
        topBar = { FloatingGlassHeaderBar(title = l10n.sendTrackers, showBack = true, onBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .padding(24.dp),
        ) {
            Text(l10n.chooseTrackersToSend, style = AppText.headline)
            Spacer(Modifier.height(16.dp))
            rows.forEach { (id, tracker) ->
                val connected = tracker.isConnected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = labelFor(id),
                        style = AppText.body,
                        modifier = Modifier.weight(1f),
                    )
                    if (connected) {
                        Checkbox(
                            checked = id in selected,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (id !in selected) selected.add(id)
                                } else {
                                    selected.remove(id)
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("send_tracker_checkbox_$id"),
                        )
                    } else {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    tracker.connect()
                                    busy = false
                                    if (tracker.isConnected && id !in selected) {
                                        selected.add(id)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("send_tracker_connect_$id"),
                        ) {
                            Text(l10n.connect)
                        }
                    }
                }
            }
            if (!error.isNullOrEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(error!!, style = AppText.caption.copy(color = Color.Red))
            }
            Spacer(Modifier.weight(1f))
            PairPrimaryButton(
                label = l10n.sendToTV,
                busy = busy,
                testTag = "send_trackers_submit_button",
                onClick = {
                    if (code == null || nonce == null || selected.isEmpty()) {
                        error = l10n.pickAtLeastOneTracker
                        return@PairPrimaryButton
                    }
                    if (!sl.isRegistered<TrackerRelay>() || !sl.isRegistered<TvPairingService>()) return@PairPrimaryButton
                    busy = true
                    error = null
                    scope.launch {
                        val ok = runCatching {
                            val packed = sl<TrackerRelay>().pack(only = selected.toSet())
                            val blob = TrackerRelayCrypto.encrypt(packed.encode(), nonce)
                            sl<TvPairingService>().approve(
                                code = code,
                                trackerBlob = blob,
                                trackersOnly = true,
                            )
                        }.getOrDefault(false)
                        busy = false
                        if (ok) {
                            onBack()
                        } else {
                            error = l10n.sendFailedTryAgain
                        }
                    }
                },
            )
        }
    }
}

/**
 * TV: dual-QR tracker connection relay screen.
 */
@Composable
fun TvTrackerConnectScreen(
    trackerId: String,
    onBack: () -> Unit,
    onConnected: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val l10n = appStrings()
    val label = when (trackerId) {
        "anilist" -> l10n.anilist
        "mal" -> l10n.myAnimeList
        "simkl" -> l10n.simkl
        else -> trackerId
    }
    val svc = remember { if (sl.isRegistered<TvPairingService>()) sl<TvPairingService>() else null }
    var code by remember { mutableStateOf<String?>(null) }
    var nonce by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(trackerId) {
        val service = svc ?: return@LaunchedEffect
        val start = try {
            service.startPairing("TV · $label")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            error = "Couldn't start. Try again."
            return@LaunchedEffect
        }
        code = start.code
        nonce = start.nonce
        while (isActive) {
            delay(2_000L)
            val res = try {
                service.poll(start.code, start.tvSecret)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                continue
            }
            if (res is PairPoll.Approved) {
                val blob = res.trackerBlob
                val n = start.nonce
                val appliedOk = if (!blob.isNullOrEmpty() && sl.isRegistered<TrackerRelay>()) {
                    runCatching {
                        val json = TrackerRelayCrypto.decrypt(blob, n)
                        trackerId in sl<TrackerRelay>().unpack(TrackerBlob.decode(json))
                    }.getOrDefault(false)
                } else {
                    false
                }
                if (appliedOk) {
                    onConnected()
                } else {
                    error = "Couldn't read the tracker. Try again."
                }
                break
            } else if (res is PairPoll.Expired) {
                error = l10n.codeExpired
                break
            }
        }
    }

    Scaffold(containerColor = AppColors.bg) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TvBackHeader(title = "Connect $label", onBack = onBack)
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val currentCode = code
                val currentNonce = nonce
                if (currentCode == null) {
                    if (error != null) {
                        Text(error!!, style = AppText.body)
                    } else {
                        CircularProgressIndicator(color = AppColors.accent)
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(36.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            QrOptionColumn(
                                data = PairLink.deepLink(
                                    code = currentCode,
                                    nonce = currentNonce,
                                    trackers = true,
                                ),
                                title = l10n.haveTheApp,
                                subtitle = l10n.openZangetsuOnYourNphoneAndScan,
                            )
                            QrOptionColumn(
                                data = PairLink.trackerWebLink(
                                    code = currentCode,
                                    nonce = currentNonce.orEmpty(),
                                    tracker = trackerId,
                                ),
                                title = l10n.noApp,
                                subtitle = "Scan to log in with\n$label in your browser",
                            )
                        }
                        if (!error.isNullOrEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            Text(error!!, style = AppText.caption.copy(color = Color.Red))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrOptionColumn(
    data: String,
    title: String,
    subtitle: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(16.dp),
        ) {
            QrCodeImage(
                data = data,
                contentDescription = title,
                modifier = Modifier.size(200.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = AppText.title)
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            textAlign = TextAlign.Center,
            style = AppText.body.copy(color = AppColors.textSecondary),
        )
    }
}

@Composable
private fun PairPrimaryButton(
    label: String,
    busy: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = !busy,
        colors = ButtonDefaults.buttonColors(
            containerColor = AppColors.accent,
            contentColor = Color.White,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag(testTag),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = Color.White,
            )
        } else {
            Text(label, style = AppText.headline.copy(color = Color.White))
        }
    }
}
