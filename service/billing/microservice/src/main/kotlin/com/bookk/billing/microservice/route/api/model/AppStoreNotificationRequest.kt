package com.bookk.billing.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal class AppStoreNotificationRequest(val signedPayload: String) {

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(body: String): AppStoreNotificationRequest? {
            return runCatching { json.decodeFromString<AppStoreNotificationRequest>(body) }.getOrNull()
        }
    }
}
