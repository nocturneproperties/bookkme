package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.client.BearerTokenAuthenticator
import com.bookk.core.readSecret

private const val BUNDLE_ID = "APPLICATION_APP_STORE_BUNDLE_ID"
private const val APP_ID = "APPLICATION_APP_STORE_APP_ID"
private const val KEY_ID = "APPLICATION_APP_STORE_KEY_ID"
private const val ISSUER_ID = "APPLICATION_APP_STORE_ISSUER_ID"
private const val PRIVATE_KEY = "APPLICATION_APP_STORE_PRIVATE_KEY"
private const val PRODUCT_SUFFIX = "APPLICATION_APP_STORE_PRODUCT_SUFFIX"

internal class AppStoreSettings(
    val bundleId: String,
    val appId: Long,
    val authenticator: BearerTokenAuthenticator,
)

internal fun appStoreSettings(environment: (String) -> String?): AppStoreSettings? {
    val values = readGivenValues(environment)
    if (values.isEmpty()) return null
    requireComplete(values)

    return AppStoreSettings(
        bundleId = values.getValue(BUNDLE_ID),
        appId = appIdOf(values),
        authenticator = authenticatorOf(values),
    )
}

internal fun appStoreProductSuffix(environment: (String) -> String?): String {
    return environment(PRODUCT_SUFFIX).orEmpty().trim()
}

private fun readGivenValues(environment: (String) -> String?): Map<String, String> {
    return buildMap {
        put(BUNDLE_ID, environment(BUNDLE_ID))
        put(APP_ID, environment(APP_ID))
        put(KEY_ID, environment(KEY_ID))
        put(ISSUER_ID, environment(ISSUER_ID))
        put(PRIVATE_KEY, readSecret(PRIVATE_KEY, environment))
    }
        .mapValues { it.value.orEmpty().trim() }
        .filterValues { it.isNotEmpty() }
}

private fun requireComplete(values: Map<String, String>) {
    val missing = listOf(BUNDLE_ID, APP_ID, KEY_ID, ISSUER_ID, PRIVATE_KEY) - values.keys
    require(missing.isEmpty()) { "The App Store needs all of its settings, missing: ${missing.joinToString()}" }
}

private fun appIdOf(values: Map<String, String>): Long {
    return requireNotNull(values.getValue(APP_ID).toLongOrNull()) { "$APP_ID must be the app's numeric Apple ID" }
}

private fun authenticatorOf(values: Map<String, String>): BearerTokenAuthenticator {
    val authenticator = runCatching {
        BearerTokenAuthenticator(
            values.getValue(PRIVATE_KEY),
            values.getValue(KEY_ID),
            values.getValue(ISSUER_ID),
            values.getValue(BUNDLE_ID),
        )
    }
    return requireNotNull(authenticator.getOrNull()) { "$PRIVATE_KEY is not a private key from App Store Connect" }
}
