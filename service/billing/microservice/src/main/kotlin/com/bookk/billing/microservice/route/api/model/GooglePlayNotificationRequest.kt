package com.bookk.billing.microservice.route.api.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal class GooglePlayNotificationRequest(val message: PubSubMessage) {

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(body: String): GooglePlayNotificationRequest? {
            return runCatching { json.decodeFromString<GooglePlayNotificationRequest>(body) }.getOrNull()
        }
    }
}
