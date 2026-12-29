/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/aniyomi/aniyomi_extension_service.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.aniyomi

import android.content.Context
import com.example.core.di.sl
import com.example.core.hive.SourceOriginStore
import com.example.core.hive.isBoxOpen
import com.example.core.hive.openBoxSafelyBlocking
import com.example.core.logging.AppLogger
import com.example.core.models.SourcePref
import com.example.core.platform.AppPaths
import com.example.core.provider.AniyomiManager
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
 * Service wrapping native Aniyomi extension loading, repo APK installs,
 * extension settings, and update checks.
 */
class AniyomiExtensionService(
    private val contextProvider: (() -> Context?)? = appContextProvider,
    private val profileSources: (() -> RegistryProfileSourcesBridge?)? = {
        sl.getOrNull<RegistryProfileSourcesBridge>()
    },
    private val snackNotifier: ((String) -> Unit)? = globalSnackHook,
) {
    suspend fun installExtension(apkPath: String) {
        AniyomiChannelBridge.bridge?.invokeVoid(
            "installExtension",
            mapOf("apkPath" to apkPath),
        )
    }

    suspend fun loadInstalled(dir: String) {
        AniyomiChannelBridge.bridge?.invokeVoid(
            "loadInstalled",
            mapOf("dir" to dir),
        )
    }

    suspend fun listSources(): List<AniyomiSourceInfo> {
        val raw = AniyomiChannelBridge.bridge?.invokeString("listSources", emptyMap())
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<AniyomiSourceInfo>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(AniyomiSourceInfo.fromJson(jsonObjectToMap(obj)))
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun getFilterList(sourceId: Long): String? = try {
        AniyomiChannelBridge.bridge?.invokeString(
            "getFilterList",
            mapOf("sourceId" to sourceId),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    suspend fun hasSourceSettings(sourceId: Long): Boolean = try {
        AniyomiChannelBridge.bridge?.invokeBool(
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
            AniyomiChannelBridge.bridge?.invokeVoid(
                "openSourceSettings",
                mapOf("sourceId" to sourceId),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[aniyomi] openSourceSettings($sourceId) failed: $e",
                level = "E",
            )
        }
    }

    suspend fun readSourceSettings(sourceId: Long): List<SourcePref>? = try {
        val raw = AniyomiChannelBridge.bridge?.invokeList(
            "readSourceSettings",
            mapOf("sourceId" to sourceId),
        )
        SourcePref.listFrom(raw)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLogger.instance.log(
            "[aniyomi] readSourceSettings($sourceId) failed: $e",
            level = "E",
        )
        null
    }

    suspend fun writeSourceSetting(
        sourceId: Long,
        key: String,
        value: Any?,
    ): Boolean = try {
        AniyomiChannelBridge.bridge?.invokeBool(
            "writeSourceSetting",
            mapOf("sourceId" to sourceId, "key" to key, "value" to value),
        ) ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLogger.instance.log(
            "[aniyomi] writeSourceSetting($key) failed: $e",
            level = "E",
        )
        false
    }

    suspend fun installFromRepo(
        entry: AniyomiRepoEntry,
        httpClient: OkHttpClient? = null,
        apkDirectory: File? = null,
        downloader: (suspend (url: String, savePath: String) -> Unit)? = null,
        manager: AniyomiManager? = null,
        claim: Boolean = true,
    ): List<AniyomiProvider> = installQueue.run(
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
        manager: AniyomiManager?,
        claim: Boolean,
    ): List<AniyomiProvider> {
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
                val mgr = manager ?: sl.getOrNull<AniyomiManager>()
                if (deviceHas &&
                    mgr != null &&
                    !owners.isVisible(AniyomiManager.NS_ANI, entry.pkg)
                ) {
                    owners.addOwner(
                        AniyomiManager.NS_ANI,
                        entry.pkg,
                        alreadyOnDevice = true,
                    )
                    return mgr.allInstalled.filterIsInstance<AniyomiProvider>()
                        .filter { it.pkg == entry.pkg }
                }
            }

            val apkDir = apkDirectory ?: run {
                val ctx = contextProvider?.invoke()
                    ?: throw IllegalStateException("AniyomiExtensionService.appContextProvider unset")
                AppPaths.writableAppSubdir(ctx, "aniyomi")
            }
            withContext(Dispatchers.IO) {
                if (!apkDir.exists()) apkDir.mkdirs()
            }
            val apkPath = File(apkDir, "${entry.pkg}.apk").path

            val providers = replaceApk(
                apkPath = apkPath,
                keepOld = deviceHas,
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
                        .map { AniyomiProvider(info = it) }
                },
            )

            installedBox?.put(entry.pkg, apkPath)
            SourceOriginStore.record(
                entry.pkg,
                AniyomiRepo.normalizeBase(entry.repoBaseUrl),
            )

            val effectiveManager = manager ?: sl.getOrNull<AniyomiManager>()
            effectiveManager?.registerAll(providers)
            val ids = providers.mapTo(HashSet()) { it.sourceId }
            effectiveManager?.removeWhere { p ->
                p is AniyomiProvider && p.pkg == entry.pkg && !ids.contains(p.sourceId)
            }

            if (claim && owners != null) {
                owners.addOwner(
                    AniyomiManager.NS_ANI,
                    entry.pkg,
                    alreadyOnDevice = deviceHas,
                )
            }
            providers
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.instance.log(
                "[aniyomi] installFromRepo(${entry.pkg}) failed: $e",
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
                    "[aniyomi] download mirror failed (${e.message}): $u",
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
    ): List<AniyomiUpdate> = try {
        val entries = if (fetchIndex != null) {
            fetchIndex(repoUrl)
        } else {
            AniyomiRepo.fetchIndex(repoUrl)
        }
        val out = ArrayList<AniyomiUpdate>()
        for (e in entries) {
            val installed = installedCodes[e.pkg]
            if (installed != null && e.code > installed) {
                out.add(
                    AniyomiUpdate(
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
            "[aniyomi] checkRepoForUpdates($repoUrl) failed: $e",
            level = "W",
        )
        emptyList()
    }

    companion object {
        const val INSTALLED_BOX_NAME = "aniyomi_installed"
        private const val APK_DOWNLOAD_TIMEOUT_SECONDS = 180L
        private const val APK_CONNECT_TIMEOUT_SECONDS = 30L
        private val installQueue = ApkInstallQueue<List<AniyomiProvider>>()

        @Volatile
        var appContextProvider: (() -> Context?)? = null

        @Volatile
        var globalSnackHook: ((String) -> Unit)? = null
    }
}

/** Rewrites a `raw.githubusercontent.com` URL to its jsDelivr CDN equivalent. */
fun jsdelivrMirror(url: String): String? {
    val u = url.toHttpUrlOrNull() ?: return null
    if (u.host != "raw.githubusercontent.com") return null
    val segs = u.pathSegments.filter { it.isNotEmpty() }
    if (segs.size < 4) return null
    val owner = segs[0]
    val repo = segs[1]
    val ref = segs[2]
    val path = segs.drop(3).joinToString("/")
    return "https://cdn.jsdelivr.net/gh/$owner/$repo@$ref/$path"
}

/** GitHub-raw download mirrors, tried in order after the direct fetch fails. */
fun githubMirrors(url: String): List<String> {
    val u = url.toHttpUrlOrNull() ?: return emptyList()
    if (u.host != "raw.githubusercontent.com") return emptyList()
    val segs = u.pathSegments.filter { it.isNotEmpty() }
    if (segs.size < 4) return emptyList()
    val owner = segs[0]
    val repo = segs[1]
    val ref = segs[2]
    val path = segs.drop(3).joinToString("/")
    return listOf(
        "https://cdn.jsdelivr.net/gh/$owner/$repo@$ref/$path",
        "https://gh-proxy.com/$url",
        "https://cdn.statically.io/gh/$owner/$repo/$ref/$path",
    )
}
