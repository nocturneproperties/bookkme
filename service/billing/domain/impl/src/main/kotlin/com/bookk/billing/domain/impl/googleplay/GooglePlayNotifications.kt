package com.bookk.billing.domain.impl.googleplay

import com.google.api.client.http.HttpTransport
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.webtoken.JsonWebToken
import com.google.auth.oauth2.TokenVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.concurrent.ExecutionException
import kotlin.io.encoding.Base64

internal class GooglePlayNotifications(
    private val settings: GooglePlaySettings,
    private val httpTransport: HttpTransport = NetHttpTransport(),
) {
    private val tokenVerifier = TokenVerifier
        .newBuilder()
        .setAudience(settings.packageName)
        .setIssuer(GOOGLE)
        .setCertificatesLocation(GOOGLE_KEYS)
        .setHttpTransportFactory { httpTransport }
        .build()

    suspend fun verify(pushToken: String, data: String): GooglePlayNotification? {
        if (!isSentByGoogle(pushToken)) return null

        return runCatching { read(data) }.getOrNull()
    }

    private suspend fun isSentByGoogle(pushToken: String): Boolean = withContext(Dispatchers.IO) {
        try {
            isIssuedToOurAccount(tokenVerifier.verify(pushToken).payload)
        } catch (_: IllegalArgumentException) {
            false
        } catch (e: TokenVerifier.VerificationException) {
            logRefusal(e.message.orEmpty().substringBefore(':'))
            val areKeysUnavailable = e.cause is ExecutionException
            if (areKeysUnavailable) throw e
            false
        }
    }

    private fun isIssuedToOurAccount(token: JsonWebToken.Payload): Boolean {
        val isOurs = token["email"] == settings.serviceAccount.clientEmail && token["email_verified"] == true
        if (!isOurs) logRefusal("its token belongs to another account")
        return isOurs
    }

    private fun logRefusal(reason: String) {
        logger.warn("Refused a Google Play notification: $reason")
    }

    private fun read(data: String): GooglePlayNotification {
        val content = Json.parseToJsonElement(Base64.decode(data).decodeToString()).jsonObject
        val packageName = content.getValue("packageName").jsonPrimitive.content
        val kind = content.keys.find { it.endsWith("Notification") }
        val change = SUBSCRIPTION_CHANGES.firstNotNullOfOrNull { content[it] }?.jsonObject
        val type = change?.text("notificationType")
        return GooglePlayNotification(
            description = listOfNotNull(kind, type, "for $packageName").joinToString(" "),
            purchaseToken = change?.text("purchaseToken").takeIf { packageName == settings.packageName },
        )
    }

    private fun JsonObject.text(name: String): String? {
        return get(name)?.jsonPrimitive?.content
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(GooglePlayNotifications::class.java)
        const val GOOGLE = "https://accounts.google.com"
        const val GOOGLE_KEYS = "https://www.googleapis.com/oauth2/v3/certs"
        val SUBSCRIPTION_CHANGES = listOf("subscriptionNotification", "voidedPurchaseNotification")
    }
}
