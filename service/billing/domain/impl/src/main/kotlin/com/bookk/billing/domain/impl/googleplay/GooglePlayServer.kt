package com.bookk.billing.domain.impl.googleplay

import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.HttpRequestInitializer
import com.google.api.client.http.HttpTransport
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.androidpublisher.AndroidPublisher
import com.google.api.services.androidpublisher.AndroidPublisherScopes
import com.google.api.services.androidpublisher.model.SubscriptionPurchasesAcknowledgeRequest
import com.google.auth.http.HttpCredentialsAdapter
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.seconds

internal class GooglePlayServer(
    private val settings: GooglePlaySettings,
    private val httpTransport: HttpTransport = NetHttpTransport(),
) {
    private val purchases = connect().purchases()

    suspend fun findSubscription(purchaseToken: String): GooglePlaySubscription? = withContext(Dispatchers.IO) {
        try {
            GooglePlaySubscription(purchases.subscriptionsv2().get(settings.packageName, purchaseToken).execute())
        } catch (e: GoogleJsonResponseException) {
            if (isUnknownToken(e)) return@withContext null
            logRefusal(e)
            throw e
        }
    }

    suspend fun acknowledge(productId: String, purchaseToken: String): Unit = withContext(Dispatchers.IO) {
        try {
            purchases
                .subscriptions()
                .acknowledge(settings.packageName, productId, purchaseToken, SubscriptionPurchasesAcknowledgeRequest())
                .execute()
        } catch (e: GoogleJsonResponseException) {
            logRefusal(e)
            throw e
        }
    }

    private fun connect(): AndroidPublisher {
        return AndroidPublisher
            .Builder(httpTransport, GsonFactory.getDefaultInstance(), signInWithTimeout())
            .setApplicationName(APPLICATION_NAME)
            .build()
    }

    private fun signInWithTimeout(): HttpRequestInitializer {
        val credentials = settings.serviceAccount
            .toBuilder()
            .setHttpTransportFactory { httpTransport }
            .setScopes(listOf(AndroidPublisherScopes.ANDROIDPUBLISHER))
            .build()
        val signIn = HttpCredentialsAdapter(credentials)
        return HttpRequestInitializer { request ->
            signIn.initialize(request)
            request.connectTimeout = REQUEST_TIMEOUT_MILLIS
            request.readTimeout = REQUEST_TIMEOUT_MILLIS
        }
    }

    private fun isUnknownToken(refusal: GoogleJsonResponseException): Boolean {
        return refusal.statusCode in UNKNOWN_TOKEN_STATUSES && reasonOf(refusal) != UNKNOWN_APP
    }

    private fun logRefusal(refusal: GoogleJsonResponseException) {
        logger.warn("Google Play refused a request with HTTP ${refusal.statusCode}, reason ${reasonOf(refusal)}")
    }

    private fun reasonOf(refusal: GoogleJsonResponseException): String? {
        return refusal.details?.errors?.firstOrNull()?.reason
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(GooglePlayServer::class.java)
        val REQUEST_TIMEOUT_MILLIS = 10.seconds.inWholeMilliseconds.toInt()
        const val APPLICATION_NAME = "BookkMe-Billing"
        const val UNKNOWN_APP = "applicationNotFound"
        val UNKNOWN_TOKEN_STATUSES = setOf(
            HttpStatusCode.BadRequest.value,
            HttpStatusCode.NotFound.value,
            HttpStatusCode.Gone.value,
        )
    }
}
