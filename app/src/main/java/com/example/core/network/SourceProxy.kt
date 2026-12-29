/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/network/source_proxy.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.SocketFactory

enum class SourceProxyProtocol {
    http,
    socks5,
}

@JsonClass(generateAdapter = true)
internal data class SourceProxyConfigDto(
    val protocol: String,
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
)

class SourceProxyConfig(
    val protocol: SourceProxyProtocol,
    host: String,
    val port: Int,
    val username: String = "",
    val password: String = "",
) {
    val host: String = host.trim().replace(BRACKETED_IPV6_REGEX, "$1")

    init {
        if (port !in 1..65535) {
            throw IllegalArgumentException("Enter a port between 1 and 65535.")
        }
        val isIpLiteral = isIpAddressLiteral(this.host)
        if (!isIpLiteral && (this.host.length > 253 || !HOSTNAME_REGEX.matches(this.host))) {
            throw IllegalArgumentException("Enter a hostname or IP address.")
        }
        if (username.isEmpty() != password.isEmpty() ||
            (username.contains(':') && protocol == SourceProxyProtocol.http) ||
            username.toByteArray(StandardCharsets.UTF_8).size > 255 ||
            password.toByteArray(StandardCharsets.UTF_8).size > 255
        ) {
            throw IllegalArgumentException(
                "Enter a valid username and password, or leave both blank.",
            )
        }
    }

    val endpoint: String
        get() = if (host.contains(':')) "[$host]:$port" else "$host:$port"

    /**
     * Builds an [OkHttpClient] routed through this proxy with a 3 s idle
     * connection pool matching upstream `HttpClient.idleTimeout`.
     */
    fun newOkHttpClient(baseClient: OkHttpClient? = null): OkHttpClient {
        val builder = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
            .connectionPool(ConnectionPool(5, 3, TimeUnit.SECONDS))

        if (protocol == SourceProxyProtocol.http) {
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port)))
            if (username.isNotEmpty()) {
                val credential = Credentials.basic(username, password, StandardCharsets.UTF_8)
                builder.proxyAuthenticator { _, response ->
                    // Match upstream Basic-only auth and avoid looping on repeated 407s.
                    val challenge = response.challenges().firstOrNull {
                        it.scheme.equals("Basic", ignoreCase = true) && it.realm != null
                    } ?: return@proxyAuthenticator null
                    if (response.request.header("Proxy-Authorization") != null) {
                        return@proxyAuthenticator null
                    }
                    response.request.newBuilder()
                        .header("Proxy-Authorization", credential)
                        .build()
                }
            }
        } else {
            // Direct socket factory performs per-connection SOCKS5 handshake with
            // optional RFC 1929 auth — avoids global java.net.Authenticator state.
            builder.proxy(Proxy.NO_PROXY)
            builder.socketFactory(
                Socks5SocketFactory(
                    proxyHost = host,
                    proxyPort = port,
                    username = username.ifEmpty { null },
                    password = password.ifEmpty { null },
                    timeoutMs = CONNECT_TIMEOUT_MS,
                ),
            )
        }
        return builder.build()
    }

    internal fun toDto(): SourceProxyConfigDto = SourceProxyConfigDto(
        protocol = protocol.name,
        host = host,
        port = port,
        username = username,
        password = password,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SourceProxyConfig) return false
        return protocol == other.protocol &&
            host == other.host &&
            port == other.port &&
            username == other.username &&
            password == other.password
    }

    override fun hashCode(): Int {
        var result = protocol.hashCode()
        result = 31 * result + host.hashCode()
        result = 31 * result + port
        result = 31 * result + username.hashCode()
        result = 31 * result + password.hashCode()
        return result
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private val BRACKETED_IPV6_REGEX = Regex("^\\[([^\\]]+)]$")
        private val HOSTNAME_REGEX = Regex("^[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*\\.?$")
        private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

        internal fun fromDto(dto: SourceProxyConfigDto): SourceProxyConfig {
            val proto = SourceProxyProtocol.entries.firstOrNull { it.name == dto.protocol }
                ?: throw IllegalArgumentException("Unknown proxy protocol: ${dto.protocol}")
            return SourceProxyConfig(
                protocol = proto,
                host = dto.host,
                port = dto.port,
                username = dto.username,
                password = dto.password,
            )
        }

        // Strict syntactic IPv4 / IPv6 literal check (never triggers DNS resolution).
        internal fun isIpAddressLiteral(value: String): Boolean {
            if (value.isEmpty()) return false
            val v4Match = IPV4_REGEX.matchEntire(value)
            if (v4Match != null) {
                return v4Match.groupValues.drop(1).all { octet ->
                    val n = octet.toIntOrNull() ?: return false
                    n in 0..255
                }
            }
            if (!value.contains(':')) return false
            val withoutZone = value.substringBefore('%')
            if (withoutZone.isEmpty() || !withoutZone.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
                return false
            }
            val doubleColonCount = withoutZone.split("::").size - 1
            if (doubleColonCount > 1) return false
            val halves = withoutZone.split("::")
            val left = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
            val right = if (halves.size == 2 && halves[1].isNotEmpty()) halves[1].split(':') else emptyList()
            val allGroups = left + right
            var hextetCount = 0
            for (i in allGroups.indices) {
                val g = allGroups[i]
                if (g.contains('.')) {
                    if (i != allGroups.lastIndex || IPV4_REGEX.matchEntire(g) == null) return false
                    if (!isIpAddressLiteral(g)) return false
                    hextetCount += 2
                } else {
                    if (g.isEmpty() || g.length > 4) return false
                    hextetCount += 1
                }
            }
            return if (doubleColonCount == 1) hextetCount < 8 else hextetCount == 8
        }
    }
}

/**
 * Storage contract replacing `FlutterSecureStorage`. The default Android
 * implementation encrypts payloads with a hardware-backed Android Keystore
 * AES/GCM key so proxy credentials are never written in plaintext.
 */
interface SourceProxyStorage {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
    suspend fun delete(key: String)
}

/**
 * Android Keystore AES-256-GCM backed implementation of [SourceProxyStorage].
 */
class KeystoreSourceProxyStorage(context: Context) : SourceProxyStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override suspend fun read(key: String): String? = withContext(Dispatchers.IO) {
        val encoded = prefs.getString(key, null) ?: return@withContext null
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size <= GCM_IV_LENGTH) return@withContext null
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
        val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    override suspend fun write(key: String, value: String): Unit = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        prefs.edit().putString(key, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
    }

    override suspend fun delete(key: String): Unit = withContext(Dispatchers.IO) {
        prefs.edit().remove(key).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "source_proxy_secure"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "zangetsu_source_proxy_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_BITS = 128
    }
}

class SourceProxy(
    private val storage: SourceProxyStorage,
    private val moshi: Moshi = Moshi.Builder().build(),
) {
    private val adapter = moshi.adapter(SourceProxyConfigDto::class.java)

    @Volatile
    private var _config: SourceProxyConfig? = null

    val config: SourceProxyConfig?
        get() = _config

    /**
     * Hook replacing `MethodChannel('zangetsu/cloudstream').invokeMethod('setSourceProxy', ...)`.
     * Wired to native `SourceHttpProxy` once that module is migrated.
     */
    @Volatile
    var nativePushHandler: ((SourceProxyConfig?) -> Unit)? = null

    suspend fun load() {
        _config = try {
            val raw = storage.read(STORAGE_KEY)
            if (raw == null) {
                null
            } else {
                val dto = adapter.fromJson(raw)
                dto?.let(SourceProxyConfig::fromDto)
            }
        } catch (_: Exception) {
            // A stale or inaccessible secure-store entry must not prevent startup.
            null
        }
        pushToNative()
    }

    suspend fun save(config: SourceProxyConfig?) {
        if (config == null) {
            storage.delete(STORAGE_KEY)
        } else {
            storage.write(STORAGE_KEY, adapter.toJson(config.toDto()))
        }
        _config = config
        pushToNative()
    }

    /**
     * Returns a [Call.Factory] that hot-swaps its inner [OkHttpClient] whenever
     * [config] changes, matching upstream `_SourceProxyAdapter` and `_SourceProxyHttpClient`.
     */
    fun createCallFactory(baseClient: OkHttpClient? = null): Call.Factory =
        DynamicProxyCallFactory(this, baseClient)

    /**
     * Measures a `HEAD https://example.com/` round-trip through [config] with
     * an 8 s timeout, returning elapsed duration in milliseconds.
     */
    suspend fun test(config: SourceProxyConfig): Long = withContext(Dispatchers.IO) {
        val base = OkHttpClient.Builder()
            .connectTimeout(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        val client = config.newOkHttpClient(base)
        val request = Request.Builder()
            .url("https://example.com/")
            .head()
            .build()
        val startNanos = System.nanoTime()
        try {
            client.newCall(request).execute().use { response ->
                response.body?.close()
            }
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

    /**
     * CloudStream, Aniyomi/Mihon and novel sources run natively; hand them the
     * same proxy. Best-effort (no-op when handler is unset / in tests).
     */
    private fun pushToNative() {
        try {
            nativePushHandler?.invoke(_config)
        } catch (_: Throwable) {
            // Best-effort native sync.
        }
    }

    private companion object {
        const val STORAGE_KEY = "source_proxy_v1"
        const val TEST_TIMEOUT_SECONDS = 8L
    }
}

private class DynamicProxyCallFactory(
    private val settings: SourceProxy,
    private val baseClient: OkHttpClient?,
) : Call.Factory {
    private val lock = Any()
    private var activeConfig: SourceProxyConfig? = null
    private var inner: OkHttpClient = baseClient ?: OkHttpClient()

    override fun newCall(request: Request): Call {
        val client = synchronized(lock) {
            val current = settings.config
            if (current !== activeConfig) {
                inner.connectionPool.evictAll()
                inner = current?.newOkHttpClient(baseClient) ?: (baseClient ?: OkHttpClient())
                activeConfig = current
            }
            inner
        }
        return client.newCall(request)
    }
}

/**
 * Minimal RFC 1928 / RFC 1929 SOCKS5 [SocketFactory] supporting IPv4, IPv6,
 * domain names (remote DNS), and optional username/password authentication.
 */
private class Socks5SocketFactory(
    private val proxyHost: String,
    private val proxyPort: Int,
    private val username: String?,
    private val password: String?,
    private val timeoutMs: Int,
) : SocketFactory() {

    override fun createSocket(): Socket = Socks5Socket(proxyHost, proxyPort, username, password, timeoutMs)

    override fun createSocket(host: String, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress.createUnresolved(host, port), timeoutMs) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        createSocket(host, port)

    override fun createSocket(host: InetAddress, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port), timeoutMs) }

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int,
    ): Socket = createSocket(address, port)
}

private class Socks5Socket(
    private val proxyHost: String,
    private val proxyPort: Int,
    private val username: String?,
    private val password: String?,
    private val defaultTimeoutMs: Int,
) : Socket() {

    override fun connect(endpoint: java.net.SocketAddress, timeout: Int) {
        val target = endpoint as? InetSocketAddress
            ?: throw IOException("Unsupported socket address: $endpoint")
        val effectiveTimeout = if (timeout > 0) timeout else defaultTimeoutMs
        val targetHost = target.hostString
        val targetPort = target.port
        val previousSoTimeout = soTimeout

        super.connect(InetSocketAddress(proxyHost, proxyPort), effectiveTimeout)
        try {
            soTimeout = effectiveTimeout
            performHandshake(getInputStream(), getOutputStream(), targetHost, targetPort)
            soTimeout = previousSoTimeout
        } catch (e: SocketTimeoutException) {
            runCatching { close() }
            throw e
        } catch (e: IOException) {
            runCatching { close() }
            throw e
        }
    }

    private fun performHandshake(
        input: InputStream,
        output: OutputStream,
        targetHost: String,
        targetPort: Int,
    ) {
        val hasAuth = username != null && password != null
        // Greeting: VER=5, NMETHODS, METHODS
        if (hasAuth) {
            output.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
        } else {
            output.write(byteArrayOf(0x05, 0x01, 0x00))
        }
        output.flush()

        val methodReply = readFully(input, 2)
        if (methodReply[0] != 0x05.toByte()) {
            throw IOException("Invalid SOCKS5 version: ${methodReply[0].toInt() and 0xFF}")
        }
        when (methodReply[1].toInt() and 0xFF) {
            0x00 -> Unit // No authentication
            0x02 -> {
                if (!hasAuth) throw IOException("SOCKS5 proxy requires authentication.")
                val userBytes = username!!.toByteArray(StandardCharsets.UTF_8)
                val passBytes = password!!.toByteArray(StandardCharsets.UTF_8)
                val authReq = ByteArray(3 + userBytes.size + passBytes.size)
                authReq[0] = 0x01
                authReq[1] = userBytes.size.toByte()
                System.arraycopy(userBytes, 0, authReq, 2, userBytes.size)
                authReq[2 + userBytes.size] = passBytes.size.toByte()
                System.arraycopy(passBytes, 0, authReq, 3 + userBytes.size, passBytes.size)
                output.write(authReq)
                output.flush()

                val authReply = readFully(input, 2)
                if (authReply[1] != 0x00.toByte()) {
                    throw IOException("SOCKS5 authentication failed.")
                }
            }
            else -> throw IOException("SOCKS5 proxy rejected authentication methods.")
        }

        // CONNECT request using domain name ATYP=0x03 (matches SocksConnection remote DNS).
        val hostBytes = targetHost.toByteArray(StandardCharsets.UTF_8)
        if (hostBytes.size > 255) throw IOException("SOCKS5 target hostname too long.")
        val req = ByteArray(7 + hostBytes.size)
        req[0] = 0x05 // VER
        req[1] = 0x01 // CMD = CONNECT
        req[2] = 0x00 // RSV
        req[3] = 0x03 // ATYP = DOMAINNAME
        req[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
        req[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
        req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
        output.write(req)
        output.flush()

        val header = readFully(input, 4)
        if (header[0] != 0x05.toByte()) {
            throw IOException("Invalid SOCKS5 reply version.")
        }
        val status = header[1].toInt() and 0xFF
        if (status != 0x00) {
            throw IOException("SOCKS5 connect failed with code $status.")
        }
        // Drain bound address + port.
        when (header[3].toInt() and 0xFF) {
            0x01 -> readFully(input, 4 + 2)
            0x03 -> {
                val len = readFully(input, 1)[0].toInt() and 0xFF
                readFully(input, len + 2)
            }
            0x04 -> readFully(input, 16 + 2)
            else -> throw IOException("Invalid SOCKS5 ATYP in reply.")
        }
    }

    private fun readFully(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buf, offset, count - offset)
            if (read == -1) throw IOException("Unexpected EOF during SOCKS5 handshake.")
            offset += read
        }
        return buf
    }
}
