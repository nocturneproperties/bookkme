package com.bookk.billing.domain.impl.appstore

import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.io.encoding.Base64

internal object AppStoreTestSettings {

    const val BUNDLE_ID = "com.example.booking"
    const val APP_ID = 1234567890L

    val PRIVATE_KEY: String = "-----BEGIN PRIVATE KEY-----\n${generateKey()}\n-----END PRIVATE KEY-----"

    val ENVIRONMENT: Map<String, String> = mapOf(
        "APPLICATION_APP_STORE_BUNDLE_ID" to BUNDLE_ID,
        "APPLICATION_APP_STORE_APP_ID" to "$APP_ID",
        "APPLICATION_APP_STORE_KEY_ID" to "ABC123DEFG",
        "APPLICATION_APP_STORE_ISSUER_ID" to "57246542-96fe-1a63-e053-0824d011072a",
        "APPLICATION_APP_STORE_PRIVATE_KEY" to PRIVATE_KEY,
    )

    fun create(): AppStoreSettings {
        return requireNotNull(appStoreSettings(ENVIRONMENT::get))
    }

    private fun generateKey(): String {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        return Base64.encode(generator.generateKeyPair().private.encoded)
    }
}
