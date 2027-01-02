package com.bookk.billing.domain.impl.googleplay

import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.json.webtoken.JsonWebSignature
import com.google.api.client.json.webtoken.JsonWebToken
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

internal object SignedGooglePush {

    private const val KEY_ID = "test-key"
    private val GOOGLE_KEY = generateKey()

    val PUBLIC_KEYS: String = """{"keys":[{"kty":"RSA","alg":"RS256","use":"sig","kid":"$KEY_ID",""" +
        """"n":"${encodedModulus()}","e":"AQAB"}]}"""

    fun signToken(
        audience: String = GooglePlayTestSettings.PACKAGE_NAME,
        issuer: String = "https://accounts.google.com",
        email: String = GooglePlayTestSettings.CLIENT_EMAIL,
        isEmailVerified: Boolean = true,
        expiresIn: Duration = 1.hours,
        key: KeyPair = GOOGLE_KEY,
    ): String {
        val header = JsonWebSignature.Header().setAlgorithm("RS256").setKeyId(KEY_ID)
        val payload = JsonWebToken.Payload()
            .setAudience(audience)
            .setIssuer(issuer)
            .setExpirationTimeSeconds((Clock.System.now() + expiresIn).epochSeconds)
            .set("email", email)
            .set("email_verified", isEmailVerified)
        return JsonWebSignature.signUsingRsaSha256(key.private, GsonFactory.getDefaultInstance(), header, payload)
    }

    fun encodeNotification(content: String, packageName: String = GooglePlayTestSettings.PACKAGE_NAME): String {
        return encode("""{"version":"1.0","packageName":"$packageName","eventTimeMillis":"1",$content}""")
    }

    fun encodeSubscriptionNotification(type: Int, purchaseToken: String): String {
        val details = """{"version":"1.0","notificationType":$type,"purchaseToken":"$purchaseToken"}"""
        return encodeNotification(""""subscriptionNotification":$details""")
    }

    fun encode(content: String): String {
        return Base64.encode(content.encodeToByteArray())
    }

    fun generateKey(): KeyPair {
        return KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }

    private fun encodedModulus(): String {
        val modulus = (GOOGLE_KEY.public as RSAPublicKey).modulus.toByteArray()
        return Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(modulus)
    }
}
