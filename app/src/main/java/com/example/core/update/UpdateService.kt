/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/update/update_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.BuildConfig
import com.example.core.hive.SafeBox
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafely
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/** A newer release found on GitHub (or the Codeberg backup). */
data class UpdateInfo(
    /** Normalised version, e.g. `"1.3.0"`. */
    val version: String,
    /** Release notes (the GitHub release body). */
    val notes: String,
    /** Direct download URL of the chosen `.apk` asset. */
    val apkUrl: String,
    /** File name of the chosen asset (shown while downloading). */
    val assetName: String,
    /** Expected byte size of the asset (0 when unknown). */
    val apkSize: Long,
    /** True when the chosen release is a GitHub pre-release (beta). */
    val isPrerelease: Boolean = false,
)

data class ApkAssetPick(
    val name: String,
    val url: String,
    val size: Long,
)

/**
 * In-app release checker: queries public GitHub Releases (with Codeberg backup),
 * compares semver + pre-release ordering against the running build, and picks
 * the matching per-ABI asset.
 */
class UpdateService(
    private val context: Context? = null,
    private val client: OkHttpClient = defaultClient,
    private val versionProvider: () -> String = { resolveAppVersion(context) },
    private val abisProvider: () -> List<String> = { Build.SUPPORTED_ABIS.toList() },
    private val externalUrlOpener: ((String) -> Boolean)? = null,
) {
    /**
     * Queries GitHub/Codeberg for the latest release. Returns null when no update
     * applies or on any error (never throws).
     */
    suspend fun checkForUpdate(respectSkip: Boolean = false): UpdateInfo? = try {
        val beta = betaOptIn()
        val release = if (beta) newestBetaRelease() else latestStableRelease() ?: return null
        if (release == null) return null
        val rawTag = release.optString("tag_name", "").trim()
        if (rawTag.isEmpty()) return null
        val version = if (rawTag.startsWith("v") || rawTag.startsWith("V")) {
            rawTag.substring(1)
        } else {
            rawTag
        }
        val current = currentVersion()
        if (current.isNotEmpty() && compareVersions(version, current) <= 0) return null
        if (respectSkip && skippedVersion() == version) return null
        val assets = release.optJSONArray("assets") ?: JSONArray()
        val apk = pickApk(assets, abisProvider()) ?: return null
        UpdateInfo(
            version = version,
            notes = release.optString("body", "").trim(),
            apkUrl = apk.url,
            assetName = apk.name,
            apkSize = apk.size,
            isPrerelease = release.optBoolean("prerelease", false),
        )
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }

    /** GET the first URL that answers; later ones are only tried if it throws. */
    suspend fun getFirstText(urls: List<String>): String = withContext(Dispatchers.IO) {
        var last: Throwable? = null
        for (url in urls) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .get()
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        throw IllegalStateException("HTTP ${res.code} from $url")
                    }
                    return@withContext res.body?.string().orEmpty()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                last = t
            }
        }
        throw (last ?: IllegalStateException("No release endpoint responded"))
    }

    private suspend fun latestStableRelease(): JSONObject? {
        val text = getFirstText(LATEST_URLS)
        return runCatching { JSONObject(text) }.getOrNull()
    }

    private suspend fun newestBetaRelease(): JSONObject? {
        val text = getFirstText(RELEASES_URLS)
        val list = runCatching { JSONArray(text) }.getOrNull() ?: return null
        if (list.length() == 0) return null
        var best: JSONObject? = null
        var bestVer = ""
        for (i in 0 until list.length()) {
            val m = list.optJSONObject(i) ?: continue
            if (m.optBoolean("draft", false)) continue
            val tag = m.optString("tag_name", "").trim()
            if (tag.isEmpty()) continue
            val v = if (tag.startsWith("v") || tag.startsWith("V")) tag.substring(1) else tag
            if (best == null || compareVersions(v, bestVer) > 0) {
                best = m
                bestVer = v
            }
        }
        return best
    }

    fun currentVersion(): String = try {
        versionProvider()
    } catch (_: Throwable) {
        ""
    }

    /**
     * Download an APK artifact to cache dir reporting progress 0..1. Verifies exact
     * [expectedSize] when > 0 so truncated payloads fail loudly.
     */
    suspend fun downloadApk(
        url: String,
        expectedSize: Long = 0L,
        targetDir: File? = context?.applicationContext?.cacheDir,
        onProgress: ((Double) -> Unit)? = null,
    ): File = withContext(Dispatchers.IO) {
        val dir = targetDir ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "zangetsu-update.apk")
        if (file.exists()) file.delete()

        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("Download failed: HTTP ${res.code}")
            }
            val body = res.body ?: throw IllegalStateException("Empty download body")
            val total = body.contentLength()
            var received = 0L
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                FileOutputStream(file).use { out ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        received += read
                        if (total > 0L) {
                            onProgress?.invoke(received.toDouble() / total.toDouble())
                        }
                    }
                }
            }
        }

        if (expectedSize > 0L) {
            val actual = file.length()
            if (actual != expectedSize) {
                file.delete()
                throw IllegalStateException(
                    "Download incomplete ($actual/$expectedSize bytes) — please retry.",
                )
            }
        }
        file
    }

    /**
     * Opens the official GitHub release / APK URL in the system browser when no
     * custom sideload installer hook is provided (keeps Play Policy compliant
     * without requesting `REQUEST_INSTALL_PACKAGES`).
     */
    fun openReleaseUrl(url: String): Boolean {
        externalUrlOpener?.let { return it(url) }
        val ctx = context ?: return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun skipVersion(version: String) {
        box().put(SKIP_KEY, version)
    }

    private suspend fun skippedVersion(): String? = box()[SKIP_KEY] as? String

    suspend fun betaOptIn(): Boolean = (box()[BETA_KEY] as? Boolean) ?: false

    suspend fun setBetaOptIn(value: Boolean) {
        box().put(BETA_KEY, value)
    }

    private suspend fun box(): SafeBox = openBoxSafely(BOX_NAME)

    fun pickApk(assets: List<*>, abis: List<String>): ApkAssetPick? {
        val apks = ArrayList<ApkAssetPick>()
        for (a in assets) {
            val map = a as? Map<*, *> ?: continue
            val name = (map["name"] as? String).orEmpty()
            val url = (map["browser_download_url"] as? String).orEmpty()
            val size = (map["size"] as? Number)?.toLong() ?: 0L
            if (name.lowercase(Locale.US).endsWith(".apk") && url.isNotEmpty()) {
                apks.add(ApkAssetPick(name = name, url = url, size = size))
            }
        }
        return selectBestApk(apks, abis)
    }

    fun pickApk(assets: JSONArray, abis: List<String>): ApkAssetPick? {
        val apks = ArrayList<ApkAssetPick>()
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name", "")
            val url = a.optString("browser_download_url", "")
            val size = a.optLong("size", 0L)
            if (name.lowercase(Locale.US).endsWith(".apk") && url.isNotEmpty()) {
                apks.add(ApkAssetPick(name = name, url = url, size = size))
            }
        }
        return selectBestApk(apks, abis)
    }

    private fun selectBestApk(apks: List<ApkAssetPick>, abis: List<String>): ApkAssetPick? {
        if (apks.isEmpty()) return null
        fun withFrag(frag: String): ApkAssetPick? {
            val needle = frag.lowercase(Locale.US)
            return apks.firstOrNull { it.name.lowercase(Locale.US).contains(needle) }
        }
        for (abi in abis) {
            val match = withFrag(abi)
            if (match != null) return match
        }
        return withFrag("universal") ?: apks.first()
    }

    companion object {
        private const val REPO = "Spyou/Zangetsu"
        private val LATEST_URLS = listOf(
            "https://api.github.com/repos/$REPO/releases/latest",
            "https://codeberg.org/api/v1/repos/VIP-Potato/Zangetsu/releases/latest",
        )
        private val RELEASES_URLS = listOf(
            "https://api.github.com/repos/$REPO/releases?per_page=10",
            "https://codeberg.org/api/v1/repos/VIP-Potato/Zangetsu/releases?limit=10",
        )
        private const val BOX_NAME = "updates"
        private const val SKIP_KEY = "skippedVersion"
        private const val BETA_KEY = "betaOptIn"
        private val DIGITS_RE = Regex("(\\d+)")

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .writeTimeout(12, TimeUnit.SECONDS)
                .build()
        }

        private fun resolveAppVersion(context: Context?): String {
            if (context != null) {
                runCatching {
                    val pm = context.applicationContext.packageManager
                    val pkg = context.applicationContext.packageName
                    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(pkg, 0)
                    }
                    val v = info.versionName
                    if (!v.isNullOrEmpty()) return v
                }
            }
            return BuildConfig.VERSION_NAME
        }

        private data class ParsedVersion(val core: List<Int>, val pre: Int?)

        /**
         * Compare two version strings with semver pre-release ordering.
         * Returns <0 if [a] < [b], 0 if equal, >0 if [a] > [b].
         */
        fun compareVersions(a: String, b: String): Int {
            val pa = parseVersion(a)
            val pb = parseVersion(b)
            val len = maxOf(pa.core.size, pb.core.size)
            for (i in 0 until len) {
                val x = if (i < pa.core.size) pa.core[i] else 0
                val y = if (i < pb.core.size) pb.core[i] else 0
                if (x != y) return if (x < y) -1 else 1
            }
            if (pa.pre == null && pb.pre == null) return 0
            if (pa.pre == null) return 1
            if (pb.pre == null) return -1
            if (pa.pre != pb.pre) return if (pa.pre < pb.pre) -1 else 1
            return 0
        }

        private fun parseVersion(raw: String): ParsedVersion {
            var s = raw.trim()
            if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1)
            val dash = s.indexOf('-')
            val corePart = if (dash >= 0) s.substring(0, dash) else s
            val label = if (dash >= 0) s.substring(dash + 1) else null
            val core = corePart.split('.').map { it.trim().toIntOrNull() ?: 0 }
            val pre = if (label != null) {
                DIGITS_RE.find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            } else {
                null
            }
            return ParsedVersion(core = core, pre = pre)
        }
    }
}
