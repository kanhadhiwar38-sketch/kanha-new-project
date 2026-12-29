/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/nuvio/nuvio_bootstrap.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.nuvio

import android.util.Base64
import com.example.core.di.ServiceLocator
import com.example.core.metadata.Tmdb
import com.example.core.models.Episode
import com.example.core.repository.NuvioManagerBridge
import com.example.core.repository.NuvioProviderBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Locale

private const val MAX_PLUGIN_HTTP_BYTES = 2 * 1024 * 1024
private val bootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Hooks wired by `TmdbCatalogue` once `lib/core/zmode/` lands. */
object NuvioBootstrapHooks {
    @Volatile
    var tvEpisodesFetcher: (suspend (http: OkHttpClient, tmdbId: String) -> List<Episode>)? = null
}

suspend fun registerNuvioDependencies(
    services: ServiceLocator,
    manager: NuvioManager,
    network: OkHttpClient,
    catalogue: OkHttpClient,
) {
    manager.init()
    services.registerSingleton(
        instance = manager,
        dispose = { instance ->
            runCatching { instance.hashCode() }
            network.dispatcher.executorService.shutdown()
            network.connectionPool.evictAll()
        },
    )
    services.registerSingleton<NuvioManagerBridge>(manager)

    services.registerLazySingleton(
        factory = {
            NuvioRuntime(
                fetch = { req -> fetchNuvioHttp(network, req) },
                concurrency = { manager.maxConcurrentPlugins },
            )
        },
        dispose = { runtime -> runtime.dispose() },
    )

    services.registerLazySingleton(
        factory = {
            val fetcher = NuvioBootstrapHooks.tvEpisodesFetcher
            NuvioProvider(
                manager = services.get<NuvioManager>(),
                runtime = services.get<NuvioRuntime>(),
                tvEpisodes = { id ->
                    fetcher?.invoke(catalogue, id) ?: emptyList()
                },
                animeLookup = nuvioAnimeLookup(catalogue),
                tmdbApiKey = { Tmdb.apiKey },
            )
        },
    )
    services.registerLazySingleton<NuvioProviderBridge>(
        factory = { services.get<NuvioProvider>() },
    )
}

fun refreshNuvioAfterBoot(manager: NuvioManager) {
    bootstrapScope.launch {
        try {
            manager.refreshDue()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }
}

suspend fun fetchNuvioHttp(
    http: OkHttpClient,
    request: NuvioHttpRequest,
): NuvioHttpResponse = withContext(Dispatchers.IO) {
    val uri = runCatching { URI(request.url) }.getOrNull()
    val scheme = uri?.scheme?.lowercase(Locale.ROOT)
    if (uri == null ||
        (scheme != "http" && scheme != "https") ||
        uri.host.isNullOrEmpty() ||
        !uri.userInfo.isNullOrEmpty()
    ) {
        throw IllegalArgumentException("Invalid plugin HTTP URL.")
    }

    val encoded = request.bodyBase64
    if (encoded != null && encoded.length > ((MAX_PLUGIN_HTTP_BYTES + 2) / 3) * 4) {
        throw IllegalArgumentException("Plugin request exceeds 2 MiB.")
    }
    val decodedBytes = encoded?.let { Base64.decode(it, Base64.DEFAULT) }
    if ((decodedBytes?.size ?: 0) > MAX_PLUGIN_HTTP_BYTES) {
        throw IllegalArgumentException("Plugin request exceeds 2 MiB.")
    }

    val mediaType = request.headers.entries
        .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
        ?.value
        ?.toMediaTypeOrNull()

    val reqBody = when {
        decodedBytes != null -> decodedBytes.toRequestBody(mediaType)
        request.body != null -> request.body.toRequestBody(mediaType)
        request.method.equals("POST", ignoreCase = true) ||
            request.method.equals("PUT", ignoreCase = true) ||
            request.method.equals("PATCH", ignoreCase = true) -> "".toRequestBody(mediaType)
        else -> null
    }

    val builder = Request.Builder().url(request.url)
    for ((k, v) in request.headers) {
        builder.header(k, v)
    }
    builder.method(request.method, reqBody)

    val callClient = if (request.followRedirects) {
        http
    } else {
        http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }

    val call = callClient.newCall(builder.build())
    val cancelWatcher = request.cancelToken?.let { token ->
        bootstrapScope.launch {
            token.whenCancel.await()
            call.cancel()
        }
    }
    try {
        call.execute().use { resp ->
            val stream = resp.body?.byteStream()
            val out = ByteArrayOutputStream()
            if (stream != null) {
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > MAX_PLUGIN_HTTP_BYTES) {
                        throw IllegalArgumentException("Plugin response exceeds 2 MiB.")
                    }
                    out.write(buf, 0, read)
                }
            }
            val data = out.toByteArray()
            val headers = LinkedHashMap<String, String>()
            for (name in resp.headers.names()) {
                headers[name] = resp.headers.values(name).joinToString(", ")
            }
            NuvioHttpResponse(
                status = resp.code,
                statusText = resp.message,
                url = resp.request.url.toString(),
                body = String(data, Charsets.UTF_8),
                bodyBase64 = Base64.encodeToString(data, Base64.NO_WRAP),
                headers = headers,
            )
        }
    } finally {
        cancelWatcher?.cancel()
    }
}
