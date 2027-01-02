package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.model.Environment
import com.apple.itunes.storekit.verification.SignedDataVerifier
import okhttp3.Call
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

internal class AppStoreServers(
    private val settings: AppStoreSettings,
    private val rootCertificate: ByteArray = APPLE_ROOT_CERTIFICATE,
    private val httpClient: Call.Factory = appStoreHttpClient(),
) {

    private val byEnvironment = mapOf(
        Environment.PRODUCTION to connect(Environment.PRODUCTION),
        Environment.SANDBOX to connect(Environment.SANDBOX),
    )

    fun of(environment: Environment): AppStoreServer {
        return byEnvironment.getValue(environment)
    }

    fun verifyPurchase(signedTransaction: String): AppStorePurchase? {
        return byEnvironment.values.firstNotNullOfOrNull { it.verifyPurchase(signedTransaction) }
    }

    fun verifyNotification(signedPayload: String): AppStoreNotification? {
        return byEnvironment.values.firstNotNullOfOrNull { it.verifyNotification(signedPayload) }
    }

    private fun connect(environment: Environment): AppStoreServer {
        val verifier = SignedDataVerifier(
            setOf(rootCertificate.inputStream()),
            settings.bundleId,
            settings.appId,
            environment,
            CHECK_REVOCATION_ONLINE,
        )
        val apiClient = AppStoreApiClient(settings.authenticator, environment, httpClient)
        return AppStoreServer(environment, apiClient, verifier)
    }

    companion object {
        private const val CHECK_REVOCATION_ONLINE = false
        private const val APPLE_ROOT_CERTIFICATE_FILE = "/appstore/AppleRootCA-G3.cer"

        val APPLE_ROOT_CERTIFICATE: ByteArray = readAppleRootCertificate()

        private fun readAppleRootCertificate(): ByteArray {
            val stream = AppStoreServers::class.java.getResourceAsStream(APPLE_ROOT_CERTIFICATE_FILE)
            return requireNotNull(stream) { "Missing $APPLE_ROOT_CERTIFICATE_FILE" }.use { it.readBytes() }
        }
    }
}

private val REQUEST_TIMEOUT = 10.seconds

internal fun appStoreHttpClient(): OkHttpClient {
    return OkHttpClient.Builder().callTimeout(REQUEST_TIMEOUT.toJavaDuration()).build()
}
