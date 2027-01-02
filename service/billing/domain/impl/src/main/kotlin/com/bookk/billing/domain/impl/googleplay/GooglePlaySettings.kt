package com.bookk.billing.domain.impl.googleplay

import com.bookk.core.readSecret
import com.google.auth.oauth2.ServiceAccountCredentials

private const val PACKAGE_NAME = "APPLICATION_GOOGLE_PLAY_PACKAGE_NAME"
private const val SERVICE_ACCOUNT = "APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT"

internal class GooglePlaySettings(
    val packageName: String,
    val serviceAccount: ServiceAccountCredentials,
)

internal fun googlePlaySettings(environment: (String) -> String?): GooglePlaySettings? {
    val values = readGivenValues(environment)
    if (values.isEmpty()) return null
    requireComplete(values)

    return GooglePlaySettings(
        packageName = values.getValue(PACKAGE_NAME),
        serviceAccount = serviceAccountOf(values),
    )
}

private fun readGivenValues(environment: (String) -> String?): Map<String, String> {
    return mapOf(
        PACKAGE_NAME to environment(PACKAGE_NAME),
        SERVICE_ACCOUNT to readSecret(SERVICE_ACCOUNT, environment),
    )
        .mapValues { it.value.orEmpty().trim() }
        .filterValues { it.isNotEmpty() }
}

private fun requireComplete(values: Map<String, String>) {
    val missing = listOf(PACKAGE_NAME, SERVICE_ACCOUNT) - values.keys
    require(missing.isEmpty()) { "Google Play needs all of its settings, missing: ${missing.joinToString()}" }
}

private fun serviceAccountOf(values: Map<String, String>): ServiceAccountCredentials {
    val credentials = runCatching {
        ServiceAccountCredentials.fromStream(values.getValue(SERVICE_ACCOUNT).byteInputStream())
    }
    return requireNotNull(credentials.getOrNull()) { "$SERVICE_ACCOUNT is not a JSON key of a service account" }
}
