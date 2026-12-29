/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/provider/cs_repo_url.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

private val ZERO_WIDTH_REGEX = Regex("[\\u200B-\\u200D\\uFEFF]")
private val CS_PREFIX_REGEX =
    Regex("^(cloudstreamrepo://)|^(https?://cs\\.repo/\\??)", RegexOption.IGNORE_CASE)
private val ANY_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
private val HTTP_SCHEME_REGEX = Regex("^https?://", RegexOption.IGNORE_CASE)
private val SHORTCODE_PATTERN = Regex("^[a-zA-Z0-9!_-]+$")
private val AUTHORITY_PATTERN = Regex("^[A-Za-z0-9.-]+(:[0-9]+)?$")
private val TRAILING_SLASHES_REGEX = Regex("/+$")

private val WRAPPER_PAIRS = arrayOf(
    '<' to '>',
    '"' to '"',
    '\'' to '\'',
    '`' to '`',
    '\u201C' to '\u201D', // smart double quotes
    '\u2018' to '\u2019', // smart single quotes
)

private const val LOOKUP_TIMEOUT_SECONDS = 15L
private const val LOOKUP_USER_AGENT = "Mozilla/5.0 (Android) Zangetsu"

/** Injectable probe for no-redirect shortcode lookups (`Location` header). */
typealias CsShortcodeProbe = suspend (shortcode: String) -> String?

/**
 * Raised when the add-repo input cannot be turned into a fetchable URL.
 * [toString] is a user-facing sentence suitable for snackbar display.
 */
class CsRepoShortcodeException(
    val input: String,
    val reason: String,
) : Exception(formatMessage(input, reason)) {
    override fun toString(): String = formatMessage(input, reason)

    companion object {
        private fun formatMessage(input: String, reason: String): String =
            if (input.isEmpty()) {
                "Enter a repository URL or shortcode."
            } else {
                "Couldn't resolve '$input' — $reason."
            }
    }
}

/**
 * Cleans up a repository link pasted from chat/browser/docs before fetching.
 * Never throws; returns trimmed input unchanged if it cannot improve it.
 */
fun normalizeCsRepoUrl(raw: String): String {
    var s = raw.trim()
    if (s.isEmpty()) return s

    // Strip invisible zero-width characters copied from chat clients/web pages.
    s = s.replace(ZERO_WIDTH_REGEX, "").trim()

    // Repeatedly strip matched wrapper pairs (quotes, angle brackets, backticks).
    var stripped = true
    while (stripped && s.length > 1) {
        stripped = false
        for ((open, close) in WRAPPER_PAIRS) {
            if (s.startsWith(open) && s.endsWith(close)) {
                s = s.substring(1, s.length - 1).trim()
                stripped = true
                break
            }
        }
    }

    // Strip trailing sentence punctuation dragged in from prose.
    while (s.isNotEmpty()) {
        val last = s[s.length - 1]
        val isStray = last == '.' ||
            last == ',' ||
            last == ';' ||
            last == '!' ||
            ((last == ')' || last == ']') && !s.contains(if (last == ')') '(' else '['))
        if (!isStray) break
        s = s.substring(0, s.length - 1).trim()
    }
    if (s.isEmpty()) return s

    // CloudStream's own link formats: cloudstreamrepo:// and https://cs.repo/?
    if (CS_PREFIX_REGEX.containsMatchIn(s)) {
        s = s.replaceFirst(CS_PREFIX_REGEX, "").trim()
        if (s.isEmpty()) return s
        return if (hasScheme(s)) s else "https://$s"
    }

    if (hasScheme(s)) return s
    if (looksLikeHost(s)) return "https://$s"
    return s
}

/**
 * Async half of CloudStream's `parseRepoUrl`: passes direct HTTP(S) URLs
 * through, expands short codes via `cutt.ly/<code>` or `!code` via `py.md/<code>`
 * with redirects disabled, and validates the `Location` target.
 */
suspend fun resolveCsRepoUrl(
    raw: String,
    probe: CsShortcodeProbe? = null,
): String {
    val normalized = normalizeCsRepoUrl(raw)
    if (normalized.isEmpty()) {
        throw CsRepoShortcodeException("", "enter a repository URL or shortcode")
    }
    if (isHttpUrl(normalized)) return normalized
    if (!SHORTCODE_PATTERN.matches(normalized)) {
        throw CsRepoShortcodeException(normalized, "that is not a repository URL or shortcode")
    }

    val location = try {
        (probe ?: ::defaultProbeShortcode)(normalized)
    } catch (_: SocketTimeoutException) {
        throw CsRepoShortcodeException(normalized, "the lookup timed out")
    } catch (_: SocketException) {
        throw CsRepoShortcodeException(normalized, "network error")
    } catch (_: Exception) {
        throw CsRepoShortcodeException(normalized, "the lookup failed")
    }

    return validShortcodeTarget(location)
        ?: throw CsRepoShortcodeException(normalized, "the code did not lead to a repository URL")
}

/** Whether [url] is already one of the persisted CloudStream repos. */
fun csRepoUrlIsInstalled(repos: Iterable<Map<*, *>>, url: String): Boolean =
    repos.any { (it["url"]?.toString() ?: "") == url }

private fun hasScheme(s: String): Boolean = ANY_SCHEME_REGEX.containsMatchIn(s)

private fun isHttpUrl(s: String): Boolean = HTTP_SCHEME_REGEX.containsMatchIn(s)

private fun looksLikeHost(s: String): Boolean {
    val firstSlash = s.indexOf('/')
    val authority = if (firstSlash == -1) s else s.substring(0, firstSlash)
    if (authority.isEmpty() || !authority.contains('.')) return false
    if (authority.startsWith('.') || authority.endsWith('.')) return false
    return AUTHORITY_PATTERN.matches(authority)
}

internal fun validShortcodeTarget(location: String?): String? {
    if (location == null) return null
    val target = location.trim()
    if (target.isEmpty() || !isHttpUrl(target)) return null
    if (target.startsWith("https://cutt.ly/404") || target.startsWith("https://py.md/404")) {
        return null
    }
    val withoutSlash = target.replace(TRAILING_SLASHES_REGEX, "")
    if (withoutSlash == "https://cutt.ly" || withoutSlash == "https://py.md") {
        return null
    }
    return target
}

private suspend fun defaultProbeShortcode(shortcode: String): String? = withContext(Dispatchers.IO) {
    val isPy = shortcode.startsWith('!')
    val host = if (isPy) "py.md" else "cutt.ly"
    val code = if (isPy) shortcode.substring(1) else shortcode
    val url = "https://$host/$code"
    try {
        requestLocation(url, pinnedAddress = null, host = host)
    } catch (error: Exception) {
        // py.md has no fallback in CloudStream; only cutt.ly gets the DoH retry.
        if (isPy) throw error
        val address = cloudflareLookup(host) ?: throw error
        try {
            requestLocation(url, pinnedAddress = address, host = host)
        } catch (_: Exception) {
            throw error
        }
    }
}

private fun requestLocation(
    url: String,
    pinnedAddress: String?,
    host: String,
): String? {
    val builder = OkHttpClient.Builder()
        .connectTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
    if (pinnedAddress != null) {
        // Pin DNS resolution to the DoH IP while keeping host/SNI/cert verification on `host`.
        builder.dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                if (hostname.equals(host, ignoreCase = true)) {
                    listOf(InetAddress.getByName(pinnedAddress))
                } else {
                    Dns.SYSTEM.lookup(hostname)
                }
        })
    }
    val client = builder.build()
    val req = Request.Builder()
        .url(url)
        .header("User-Agent", LOOKUP_USER_AGENT)
        .header("Accept", "*/*")
        .build()
    return client.newCall(req).execute().use { resp ->
        resp.header("Location")
    }
}

private fun cloudflareLookup(host: String): String? = try {
    val client = OkHttpClient.Builder()
        .connectTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
    val url = "https://cloudflare-dns.com/dns-query".toHttpUrlOrNull()
        ?.newBuilder()
        ?.addQueryParameter("name", host)
        ?.addQueryParameter("type", "A")
        ?.build()
        ?: return null
    val req = Request.Builder()
        .url(url)
        .header("Accept", "application/dns-json")
        .build()
    client.newCall(req).execute().use { resp ->
        if (resp.code != 200) return@use null
        val body = resp.body?.string().orEmpty()
        val answers = JSONObject(body).optJSONArray("Answer") ?: return@use null
        for (i in 0 until answers.length()) {
            val answer = answers.optJSONObject(i) ?: continue
            if (answer.optInt("type") == 1) {
                val data = answer.optString("data")
                if (data.isNotEmpty()) return@use data
            }
        }
        null
    }
} catch (_: IOException) {
    null
} catch (_: Exception) {
    null
}
