package com.bookk.billing.domain.impl.googleplay

import java.security.KeyPairGenerator
import kotlin.io.encoding.Base64

internal object GooglePlayTestSettings {

    const val PACKAGE_NAME = "com.example.booking"
    const val CLIENT_EMAIL = "billing@example.iam.gserviceaccount.com"

    val SERVICE_ACCOUNT: String = """
        {
          "type": "service_account",
          "project_id": "example",
          "private_key_id": "1",
          "private_key": "-----BEGIN PRIVATE KEY-----\n${generateKey()}\n-----END PRIVATE KEY-----\n",
          "client_email": "$CLIENT_EMAIL",
          "client_id": "1",
          "token_uri": "https://oauth2.googleapis.com/token"
        }
    """.trimIndent()

    val ENVIRONMENT: Map<String, String> = mapOf(
        "APPLICATION_GOOGLE_PLAY_PACKAGE_NAME" to PACKAGE_NAME,
        "APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT" to SERVICE_ACCOUNT,
    )

    fun create(): GooglePlaySettings {
        return requireNotNull(googlePlaySettings(ENVIRONMENT::get))
    }

    private fun generateKey(): String {
        val generator = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        return Base64.encode(generator.generateKeyPair().private.encoded)
    }
}
