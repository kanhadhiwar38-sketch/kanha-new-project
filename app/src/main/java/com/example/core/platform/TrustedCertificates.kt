/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/platform/trusted_certificates.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.platform

import android.content.Context
import androidx.annotation.RawRes
import com.example.R
import okhttp3.OkHttpClient
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Supplements an older Android trust store with Mozilla's public CA roots.
 *
 * Existing platform roots remain available. This does not accept arbitrary
 * self-signed certificates or bypass certificate expiry/hostname validation.
 * Native Android clients use the same PEM via `network_security_config.xml`.
 *
 * Redistributed Mozilla CA bundle license: `LICENSE-MPL-2.0.txt` in project root.
 */
object TrustedCertificates {
    const val CA_BUNDLE_LICENSE_NAME = "Mozilla CA certificate bundle"
    const val CA_BUNDLE_LICENSE_FILE = "LICENSE-MPL-2.0.txt"

    /**
     * Parses all X.509 certificates from [rawResId] (defaults to `res/raw/trusted_roots.pem`).
     */
    fun loadSupplementalTrustRoots(
        context: Context,
        @RawRes rawResId: Int = R.raw.trusted_roots,
    ): List<X509Certificate> = context.applicationContext.resources
        .openRawResource(rawResId)
        .use(::loadCertificatesFromStream)

    /**
     * Parses all X.509 certificates from an arbitrary PEM [InputStream]
     * (useful for isolated tests).
     */
    fun loadCertificatesFromStream(stream: InputStream): List<X509Certificate> {
        val factory = CertificateFactory.getInstance("X.509")
        return factory.generateCertificates(stream)
            .filterIsInstance<X509Certificate>()
    }

    /**
     * Builds an [X509TrustManager] that trusts both the platform's system CA
     * roots and the bundled Mozilla CA roots, preserving strict expiry and
     * chain validation.
     */
    fun createSupplementalTrustManager(
        context: Context,
        @RawRes rawResId: Int = R.raw.trusted_roots,
    ): X509TrustManager {
        val systemTrustManager = defaultSystemTrustManager()
        val supplementalCerts = loadSupplementalTrustRoots(context, rawResId)
        val supplementalTrustManager = trustManagerForCertificates(supplementalCerts)
        return CompositeX509TrustManager(systemTrustManager, supplementalTrustManager)
    }

    /**
     * Builds an [SSLSocketFactory] paired with its [X509TrustManager] using
     * system + supplemental Mozilla CA roots.
     */
    fun createSupplementalSslSocketFactory(
        context: Context,
        @RawRes rawResId: Int = R.raw.trusted_roots,
    ): Pair<SSLSocketFactory, X509TrustManager> {
        val trustManager = createSupplementalTrustManager(context, rawResId)
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), null)
        }
        return sslContext.socketFactory to trustManager
    }

    /**
     * Configures [builder] to trust both system and bundled Mozilla CA roots.
     */
    fun applyTo(
        builder: OkHttpClient.Builder,
        context: Context,
        @RawRes rawResId: Int = R.raw.trusted_roots,
    ): OkHttpClient.Builder {
        val (socketFactory, trustManager) = createSupplementalSslSocketFactory(context, rawResId)
        return builder.sslSocketFactory(socketFactory, trustManager)
    }

    private fun defaultSystemTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        return factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw IllegalStateException("No default X509TrustManager found on device.")
    }

    private fun trustManagerForCertificates(certs: List<X509Certificate>): X509TrustManager {
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            certs.forEachIndexed { index, cert ->
                setCertificateEntry("mozilla_root_$index", cert)
            }
        }
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        return factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw IllegalStateException("Unable to build supplemental X509TrustManager.")
    }
}

private class CompositeX509TrustManager(
    private val primary: X509TrustManager,
    private val supplemental: X509TrustManager,
) : X509TrustManager {

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
        try {
            primary.checkClientTrusted(chain, authType)
        } catch (primaryError: CertificateException) {
            try {
                supplemental.checkClientTrusted(chain, authType)
            } catch (_: CertificateException) {
                throw primaryError
            }
        }
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        try {
            primary.checkServerTrusted(chain, authType)
        } catch (primaryError: CertificateException) {
            try {
                supplemental.checkServerTrusted(chain, authType)
            } catch (_: CertificateException) {
                throw primaryError
            }
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> =
        primary.acceptedIssuers + supplemental.acceptedIssuers
}
