/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/mihon/mihon_extension_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.mihon

import android.content.Context
import com.example.core.aniyomi.AniyomiRepo
import com.example.core.aniyomi.AniyomiRepoEntry
import com.example.core.aniyomi.ApkInstallQueue
import com.example.core.aniyomi.githubMirrors
import com.example.core.aniyomi.replaceApk
import com.example.core.di.sl
import com.example.core.hive.SourceOriginStore
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.logging.AppLogger
import com.example.core.models.SourcePref
import com.example.core.platform.AppPaths
import com.example.core.provider.CfSolveNeeded
import com.example.core.provider.RegistryProfileSourcesBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Service wrapping native Mihon extension loading, repo APK installs,
 * extension settings, Cloudflare solver launching, and update checks.
 */
class MihonExtensionService(
    private val contextProvider: (() -> Context?)? = appContextProvider,
    private val profileSources: (() -> RegistryProfileSourcesBridge?)? = {
        sl.getOrNull<RegistryProfileSourcesBridge>()
    },
    private val snackNotifier: ((String) -> Unit)? = globalSnackHook,
) {
    suspend fun installExtension(apkPath: String) {
        MihonChannelBridge.bridge?.invokeVoid(
            "installExtension",
            mapOf("apkPath" to apkPath),
        )
    }

    suspend fun loadInstalled(dir: String) {
        MihonChannelBridge.bridge?.invokeVoid(
            "loadInstalled",
            mapOf("dir" to dir),
        )
    }

    suspend fun listSources(): List<MihonSourceInfo> {
        val raw = MihonChannelBridge.bridge?.invokeString("listSources", emptyMap())
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<MihonSourceInfo>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(MihonSourceInfo.fromJson(jsonObjToMap(obj)))
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun getFilterList(sourceId: Long): String? = try {
        MihonChannelBridge.bridge?.invokeString(
            "getFilterList",
            mapOf("sourceId" to sourceId),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    suspend fun webUrl(
        sourceId: Long,
        mangaUrl: String? = null,
        chapterUrl: String? = null,
    ): String? {
        if (mangaUrl.isNullOrEmpty() && chapterUrl.isNullOrEmpty()) return null
        return try {
            val raw = MihonChannelBridge.bridge?.invokeString(
                "webUrl",
                mapOf(
                    "sourceId" to sourceId,
                    "mangaUrl" to mangaUrl,
                    "chapterUrl" to chapterUrl,
                ),
            )
            val u = raw?.trim()
            if (u != null && (u.startsWith("http://") || u.startsWith("https://"))) u else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun hasSourceSettings(sourceId: Long): Boolean = try {
        MihonChannelBridge.bridge?.invokeBool(
            "hasSourceSettings",
            mapOf("sourceId" to sourceId),
        ) ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

    suspend fun openSourceSettings(sourceId: Long) {
        try {
            MihonChannelBridge.bridge?.invokeVoid(
                "openSourceSettings",
                mapOf("sourceId" to sourceId),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[mihon] openSourceSettings($sourceId) failed: $e",
                level = "E",
            )
        }
    }

    suspend fun readSourceSettings(sourceId: Long): List<SourcePref>? = try {
        val raw = MihonChannelBridge.bridge?.invokeList(
            "readSourceSettings",
            mapOf("sourceId" to sourceId),
        )
        SourcePref.listFrom(raw)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLogger.instance.log(
            "[mihon] readSourceSettings($sourceId) failed: $e",
            level = "E",
        )
        null
    }

    suspend fun writeSourceSetting(
        sourceId: Long,
        key: String,
        value: Any?,
    ): Boolean = try {
        MihonChannelBridge.bridge?.invokeBool(
            "writeSourceSetting",
            mapOf("sourceId" to sourceId, "key" to key, "value" to value),
        ) ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLogger.instance.log(
            "[mihon] writeSourceSetting($key) failed: $e",
            level = "E",
        )
        false
    }

    suspend fun installFromRepo(
        entry: AniyomiRepoEntry,
        httpClient: OkHttpClient? = null,
        apkDirectory: File? = null,
        downloader: (suspend (url: String, savePath: String) -> Unit)? = null,
        manager: MihonManager? = null,
        claim: Boolean = true,
    ): List<MihonProvider> = installQueue.run(
        pkg = entry.pkg,
        share = !claim,
        install = {
            performInstall(
                entry = entry,
                httpClient = httpClient,
                apkDirectory = apkDirectory,
                downloader = downloader,
                manager = manager,
                claim = claim,
            )
        },
    )

    private suspend fun performInstall(
        entry: AniyomiRepoEntry,
        httpClient: OkHttpClient?,
        apkDirectory: File?,
        downloader: (suspend (url: String, savePath: String) -> Unit)?,
        manager: MihonManager?,
        claim: Boolean,
    ): List<MihonProvider> {
        return try {
            val owners = profileSources?.invoke()
            val installedBox = if (isBoxOpen(INSTALLED_BOX_NAME)) {
                openBoxSafelyBlocking(INSTALLED_BOX_NAME)
            } else {
                null
            }
            val deviceHas = installedBox?.containsKey(entry.pkg) == true

            if (claim && owners != null) {
                if (owners.isLocked) {
                    snackNotifier?.invoke("This profile uses the main profile's sources.")
                    return emptyList()
                }
                val mgr = manager ?: sl.getOrNull<MihonManager>()
                if (deviceHas &&
                    mgr != null &&
                    !owners.isVisible(MihonManager.NS_MIHON, entry.pkg)
                ) {
                    owners.addOwner(
                        MihonManager.NS_MIHON,
                        entry.pkg,
                        alreadyOnDevice = true,
                    )
                    return mgr.allInstalled.filter { it.pkg == entry.pkg }
                }
            }

            val apkDir = apkDirectory ?: run {
                val ctx = contextProvider?.invoke()
                    ?: throw IllegalStateException("MihonExtensionService.appContextProvider unset")
                AppPaths.writableAppSubdir(ctx, "mihon")
            }
            withContext(Dispatchers.IO) {
                if (!apkDir.exists()) apkDir.mkdirs()
            }
            val apkPath = File(apkDir, "${entry.pkg}.apk").path

            val effectiveManager = manager ?: sl.getOrNull<MihonManager>()
            val loaded = deviceHas ||
                (effectiveManager?.allInstalled?.any { it.pkg == entry.pkg } == true)

            val providers = replaceApk(
                apkPath = apkPath,
                keepOld = loaded,
                download = { savePath ->
                    if (downloader != null) {
                        downloader(entry.apkUrl, savePath)
                    } else {
                        downloadApk(
                            httpClient ?: sl.getOrNull<OkHttpClient>() ?: OkHttpClient(),
                            entry.apkUrl,
                            savePath,
                        )
                    }
                },
                load = ::installExtension,
                sources = {
                    listSources()
                        .filter { it.pkg == entry.pkg }
                        .map { MihonProvider(info = it) }
                },
            )

            installedBox?.put(entry.pkg, apkPath)
            SourceOriginStore.record(
                entry.pkg,
                AniyomiRepo.normalizeBase(entry.repoBaseUrl),
            )

            effectiveManager?.registerAll(providers)
            val ids = providers.mapTo(HashSet()) { it.sourceId }
            effectiveManager?.removeWhere { p ->
                p.pkg == entry.pkg && !ids.contains(p.sourceId)
            }

            if (claim && owners != null) {
                owners.addOwner(
                    MihonManager.NS_MIHON,
                    entry.pkg,
                    alreadyOnDevice = deviceHas,
                )
            }
            providers
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[mihon] installFromRepo(${entry.pkg}) failed: $e",
                level = "E",
            )
            emptyList()
        }
    }

    private suspend fun downloadApk(
        baseClient: OkHttpClient,
        url: String,
        savePath: String,
    ) = withContext(Dispatchers.IO) {
        val downloadClient = baseClient.newBuilder()
            .connectTimeout(APK_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(APK_DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(APK_DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(APK_DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        val urls = listOf(url) + githubMirrors(url)
        var lastError: Throwable? = null
        val target = File(savePath)
        for (u in urls) {
            try {
                val req = Request.Builder().url(u).get().build()
                downloadClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty body")
                    body.byteStream().use { input ->
                        target.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
                return@withContext
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                AppLogger.instance.log(
                    "[mihon] download mirror failed (${e.message}): $u",
                    level = "W",
                )
            }
        }
        throw lastError ?: IllegalStateException("all download mirrors failed")
    }

    suspend fun checkRepoForUpdates(
        repoUrl: String,
        installedCodes: Map<String, Int>,
        fetchIndex: (suspend (url: String) -> List<AniyomiRepoEntry>)? = null,
    ): List<MihonUpdate> = try {
        val entries = if (fetchIndex != null) {
            fetchIndex(repoUrl)
        } else {
            MihonRepo.fetchIndex(repoUrl)
        }
        val out = ArrayList<MihonUpdate>()
        for (e in entries) {
            val installed = installedCodes[e.pkg]
            if (installed != null && e.code > installed) {
                out.add(
                    MihonUpdate(
                        pkg = e.pkg,
                        name = e.name,
                        installedCode = installed,
                        availableCode = e.code,
                        availableVersion = e.version,
                        entry = e,
                    ),
                )
            }
        }
        out
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLogger.instance.log(
            "[mihon] checkRepoForUpdates($repoUrl) failed: $e",
            level = "W",
        )
        emptyList()
    }

    companion object {
        const val INSTALLED_BOX_NAME = "mihon_installed"
        private const val APK_DOWNLOAD_TIMEOUT_SECONDS = 180L
        private const val APK_CONNECT_TIMEOUT_SECONDS = 30L
        private val installQueue = ApkInstallQueue<List<MihonProvider>>()

        @Volatile
        var appContextProvider: (() -> Context?)? = null

        @Volatile
        var globalSnackHook: ((String) -> Unit)? = null

        /** Drops box entry before deleting APK from disk so interrupted uninstalls stay recoverable. */
        suspend fun uninstall(pkg: String, mihonDir: File? = null): String? {
            var apkPath: String? = null
            if (isBoxOpen(INSTALLED_BOX_NAME)) {
                val box = openBoxSafelyBlocking(INSTALLED_BOX_NAME)
                apkPath = box.getString(pkg)
                box.delete(pkg)
            }
            if (apkPath == null) {
                apkPath = conventionalApkPath(pkg, mihonDir)
            }
            if (apkPath == null) {
                AppLogger.instance.log("[mihon] uninstall $pkg: no apk found for pkg", level = "W")
                return "apk not found"
            }
            return withContext(Dispatchers.IO) {
                try {
                    val f = File(apkPath)
                    if (f.exists()) f.delete()
                    null
                } catch (e: Throwable) {
                    AppLogger.instance.log(
                        "[mihon] uninstall $pkg: deleting $apkPath failed: $e",
                        level = "E",
                    )
                    e.toString()
                }
            }
        }

        private fun conventionalApkPath(pkg: String, mihonDir: File?): String? = try {
            val dir = mihonDir ?: run {
                val ctx = appContextProvider?.invoke() ?: return null
                AppPaths.writableAppSubdir(ctx, "mihon")
            }
            val f = File(dir, "$pkg.apk")
            if (f.exists()) f.path else null
        } catch (_: Throwable) {
            null
        }

        suspend fun solveCloudflare(url: String) {
            try {
                MihonChannelBridge.bridge?.invokeVoid("solveCloudflare", mapOf("url" to url))
                val host = url.toHttpUrlOrNull()?.host
                if (!host.isNullOrEmpty()) CfSolveNeeded.clear(host)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.instance.log("[mihon] solveCloudflare failed: $e", level = "E")
            }
        }

        suspend fun openSourceWebView(url: String, title: String? = null) {
            try {
                MihonChannelBridge.bridge?.invokeVoid(
                    "openSourceWebView",
                    mapOf("url" to url, "title" to title),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.instance.log("[mihon] openSourceWebView failed: $e", level = "E")
            }
        }
    }
}
