package com.bookk.billing.domain.impl.appstore

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import java.security.KeyFactory
import java.security.interfaces.ECPrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import kotlin.io.encoding.Base64

internal object SignedAppStoreData {

    val ROOT_CERTIFICATE: ByteArray = resource("test-root.cer")

    private val certificateChain = listOf("test-signer.cer", "test-intermediate.cer", "test-root.cer")
        .map { Base64.encode(resource(it)) }

    private val signingKey = KeyFactory.getInstance("EC")
        .generatePrivate(PKCS8EncodedKeySpec(resource("test-signer-key.der"))) as ECPrivateKey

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
