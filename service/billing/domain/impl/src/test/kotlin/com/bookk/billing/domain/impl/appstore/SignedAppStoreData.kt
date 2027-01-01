package com.bookk.billing.domain.impl.appstore

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import java.security.KeyFactory
import java.security.interfaces.ECPrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import kotlin.io.encoding.Base64

internal object SignedAppStoreData {

    const val TRANSACTION_ID = "2000000123456789"

    private const val SIGNED_AT = 1_830_000_000_000

    private val TRANSACTION = mapOf(
        "originalTransactionId" to TRANSACTION_ID,
        "bundleId" to AppStoreTestSettings.BUNDLE_ID,
        "productId" to "online_booking_salon.yearly",
        "environment" to "Production",
        "signedDate" to SIGNED_AT,
    )

    private val RENEWAL_INFO = mapOf("autoRenewStatus" to 1, "environment" to "Production", "signedDate" to SIGNED_AT)

    private val NOTIFICATION_DATA = mapOf(
        "appAppleId" to AppStoreTestSettings.APP_ID,
        "bundleId" to AppStoreTestSettings.BUNDLE_ID,
        "environment" to "Production",
    )

    val ROOT_CERTIFICATE: ByteArray = resource("test-root.cer")

    private val certificateChain = listOf("test-signer.cer", "test-intermediate.cer", "test-root.cer")
        .map { Base64.encode(resource(it)) }

    private val signingKey = KeyFactory.getInstance("EC")
        .generatePrivate(PKCS8EncodedKeySpec(resource("test-signer-key.der"))) as ECPrivateKey

    fun signTransaction(changes: Map<String, Any> = emptyMap()): String {
        return sign(TRANSACTION + changes)
    }

    fun signRenewalInfo(changes: Map<String, Any> = emptyMap()): String {
        return sign(RENEWAL_INFO + changes)
    }

    fun signNotification(type: String, data: Map<String, Any>, subtype: String? = null): String {
        val notification = mapOf(
            "notificationType" to type,
            "data" to NOTIFICATION_DATA + data,
            "signedDate" to SIGNED_AT,
        )
        return sign(notification + listOfNotNull(subtype?.let { "subtype" to it }))
    }

    fun sign(claims: Map<String, Any>): String {
        return JWT.create()
            .withHeader(mapOf("x5c" to certificateChain))
            .withPayload(claims)
            .sign(Algorithm.ECDSA256(signingKey))
    }

    private fun resource(name: String): ByteArray {
        val stream = requireNotNull(javaClass.getResourceAsStream("/appstore/$name")) { "Missing $name" }
        return stream.use { it.readBytes() }
    }
}
