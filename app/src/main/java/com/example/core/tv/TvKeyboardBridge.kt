/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/tv/tv_keyboard_bridge.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.tv

import android.os.Handler
import android.os.Looper
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.text.BreakIterator
import kotlin.random.Random

/**
 * A TV text box the companion phone keyboard can inspect and type into.
 */
interface TvKeyboardTarget {
    val focused: Boolean
    val editing: Boolean
    val text: String
    val hint: String
    val secure: Boolean
    val inputAction: ImeAction?
    val inputType: KeyboardType?
    val multiline: Boolean
    val maxLength: Int?

    fun setText(text: String)
    fun submit()
    fun dismiss()
}

/**
 * Native companion keyboard receiver hook (`zangetsu/companion` -> `receiverKeyboard`),
 * wired when `TvCompanionServer` is attached.
 */
object TvKeyboardReceiverHooks {
    var pushSnapshot: ((String?) -> Unit)? = null
}

/**
 * TV-side registry of the active text box, serving phone keyboard protocol v1.
 * Observes focus and text changes; never requests focus itself.
 */
class TvKeyboardBridge {
    companion object {
        val instance: TvKeyboardBridge = TvKeyboardBridge()

        val actions: Set<String> = setOf(
            "keyboardOpen",
            "keyboardInput",
            "keyboardSubmit",
            "keyboardDismiss",
        )

        private const val MAX_TEXT = 1000
        private const val MAX_HINT = 80
        private const val PUSH_DELAY_MS = 40L
        private const val TYPING_HOLD_MS = 3000L

        internal fun clipGraphemes(text: String, limit: Int): String {
            if (limit <= 0) return ""
            if (text.length <= limit) return text
            val iterator = BreakIterator.getCharacterInstance()
            iterator.setText(text)
            var end = 0
            var count = 0
            var next = iterator.next()
            while (next != BreakIterator.DONE && count < limit) {
                end = next
                count++
                next = iterator.next()
            }
            return text.substring(0, end)
        }

        private fun actionWireName(action: ImeAction?, multiline: Boolean): String {
            val resolved = action ?: if (multiline) ImeAction.Default else ImeAction.Done
            return when (resolved) {
                ImeAction.Search -> "search"
                ImeAction.Go -> "go"
                ImeAction.Next -> "next"
                ImeAction.Send -> "send"
                ImeAction.Default -> if (multiline) "newline" else "done"
                else -> "done"
            }
        }

        private fun typeWireName(type: KeyboardType?): String = when (type) {
            KeyboardType.Number, KeyboardType.Phone -> "number"
            KeyboardType.Email -> "email"
            KeyboardType.Uri -> "url"
            else -> "text"
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val targets = ArrayList<TvKeyboardTarget>()
    private val _phoneTyping = MutableStateFlow(false)
    val phoneTyping: StateFlow<Boolean> = _phoneTyping.asStateFlow()

    var isAndroidProvider: () -> Boolean = { true }

    private var started = false
    private var currentTarget: TvKeyboardTarget? = null
    private var identity: Any? = null
    private var wasEditing = false
    private var fieldId: Int = Random.nextInt(1 shl 30)
    private var dismissedField: Int? = null
    private var lastPush: String? = null
    private var pushedOnce = false

    private val clearTypingRunnable = Runnable { _phoneTyping.value = false }
    private val pushRunnable = Runnable {
        val latest = encode()
        if (pushedOnce && latest == lastPush) return@Runnable
        pushedOnce = true
        lastPush = latest
        TvKeyboardReceiverHooks.pushSnapshot?.invoke(latest)
    }

    fun start() {
        if (started) return
        started = true
        reevaluate()
    }

    fun register(target: TvKeyboardTarget) {
        if (!targets.contains(target)) {
            targets.add(target)
        }
        if (started) reevaluate()
    }

    fun unregister(target: TvKeyboardTarget) {
        targets.remove(target)
        if (started) reevaluate()
    }

    fun changed() {
        if (started) reevaluate()
    }

    fun snapshot(): Map<String, Any?>? {
        reevaluate()
        return currentSnapshot()
    }

    fun handle(request: Map<String, Any?>): Map<String, Any?> {
        reevaluate()
        val target = currentTarget
        val rawField = (request["field"] as? Number)?.toInt()
        val fieldMatches = target != null && rawField == fieldId
        val rawText = request["text"] as? String ?: ""
        val text = if (target == null) "" else truncate(rawText, target.maxLength)
        var ok = false

        try {
            when (request["action"]) {
                "keyboardOpen" -> {
                    ok = target != null
                    if (dismissedField == fieldId) dismissedField = null
                    if (ok) markTyping()
                }
                "keyboardInput" -> {
                    if (fieldMatches) {
                        if (target!!.text != text) target.setText(text)
                        markTyping()
                        ok = true
                    }
                }
                "keyboardSubmit" -> {
                    if (fieldMatches) {
                        if (target!!.text != text) target.setText(text)
                        target.submit()
                        dismissedField = fieldId
                        ok = true
                    }
                }
                "keyboardDismiss" -> {
                    if (fieldMatches) {
                        target!!.dismiss()
                        dismissedField = fieldId
                        ok = true
                    }
                }
            }
        } catch (_: Throwable) {
            ok = false
        }

        reevaluate()
        return mapOf(
            "ok" to ok,
            "keyboard" to currentSnapshot(),
        )
    }

    fun debugReset(isAndroid: (() -> Boolean)? = null) {
        started = false
        currentTarget = null
        identity = null
        wasEditing = false
        fieldId = Random.nextInt(1 shl 30)
        dismissedField = null
        handler.removeCallbacks(clearTypingRunnable)
        handler.removeCallbacks(pushRunnable)
        _phoneTyping.value = false
        lastPush = null
        pushedOnce = false
        if (isAndroid != null) this.isAndroidProvider = isAndroid
    }

    private fun markTyping() {
        _phoneTyping.value = true
        handler.removeCallbacks(clearTypingRunnable)
        handler.postDelayed(clearTypingRunnable, TYPING_HOLD_MS)
    }

    private fun reevaluate() {
        val target = targets.firstOrNull { it.focused }
        val editing = target?.editing == true
        if (target !== identity) {
            if (target != null) bump()
            identity = target
        } else if (target != null && editing && !wasEditing) {
            bump()
        }
        currentTarget = target
        wasEditing = editing
        schedulePush()
    }

    private fun bump() {
        fieldId = (fieldId + 1) and 0x3fffffff
        dismissedField = null
    }

    private fun currentSnapshot(): Map<String, Any?>? {
        val t = currentTarget ?: return null
        val secure = t.secure
        val multiline = t.multiline && !secure
        val maxLen = t.maxLength?.takeIf { it > 0 }
        return linkedMapOf<String, Any?>(
            "field" to fieldId,
            "text" to if (secure) "" else truncate(t.text, maxLen),
            "hint" to clipGraphemes(t.hint, MAX_HINT),
            "secure" to secure,
            "action" to actionWireName(t.inputAction, multiline),
            "type" to typeWireName(t.inputType),
            "multiline" to multiline,
            "maxLength" to maxLen,
            "auto" to (t.editing && fieldId != dismissedField),
        )
    }

    private fun truncate(text: String, maxLength: Int?): String {
        val limit = if (maxLength != null && maxLength in 1 until MAX_TEXT) maxLength else MAX_TEXT
        return clipGraphemes(text, limit)
    }

    private fun schedulePush() {
        if (!started || !isAndroidProvider()) return
        val json = encode()
        if (pushedOnce && json == lastPush) return
        handler.removeCallbacks(pushRunnable)
        handler.postDelayed(pushRunnable, PUSH_DELAY_MS)
    }

    private fun encode(): String? {
        val snap = currentSnapshot() ?: return null
        return JSONObject(snap).toString()
    }
}
