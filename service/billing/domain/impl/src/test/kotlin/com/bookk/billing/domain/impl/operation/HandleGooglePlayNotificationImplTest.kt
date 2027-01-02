package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.HandleGooglePlayNotification
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.impl.googleplay.FakeGooglePlay
import com.bookk.billing.domain.impl.googleplay.GooglePlayNotifications
import com.bookk.billing.domain.impl.googleplay.GooglePlayTestSettings
import com.bookk.billing.domain.impl.googleplay.SignedGooglePush
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.hours

internal class HandleGooglePlayNotificationImplTest {

    private class SutFixture(isConnected: Boolean = true) {
        val googlePlay = FakeGooglePlay()
        val notifications = GooglePlayNotifications(GooglePlayTestSettings.create(), googlePlay.httpTransport)
        val refreshSubscription = mockk<RefreshSubscription> {
            coEvery { this@mockk.invoke(any(), any()) } returns Result.success(Unit)
        }
        val sut = HandleGooglePlayNotificationImpl(notifications.takeIf { isConnected }, refreshSubscription)

        fun verifyNothingRefreshed() {
            coVerify(exactly = 0) { refreshSubscription(any(), any()) }
        }
    }

    @Test
    fun `should refresh the subscription whatever the notification says happened`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val types = 1..99

        whenn()
        val results = types.map {
            val data = SignedGooglePush.encodeSubscriptionNotification(it, PURCHASE_TOKEN)
            fixture.sut(SignedGooglePush.signToken(), data)
        }

        then()
        assertTrue(results.all { it.isSuccess })
        coVerify(exactly = types.count()) {
            fixture.refreshSubscription(SubscriptionSource.GOOGLE_PLAY, SourceSubscriptionId(PURCHASE_TOKEN))
        }
    }

    @Test
    fun `should refresh a subscription whose purchase was refunded or charged back`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val details = """{"purchaseToken":"$PURCHASE_TOKEN","orderId":"GPA.1","productType":1,"refundType":1}"""
        val data = SignedGooglePush.encodeNotification(""""voidedPurchaseNotification":$details""")

        whenn()
        val result = fixture.sut(SignedGooglePush.signToken(), data)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.refreshSubscription(SubscriptionSource.GOOGLE_PLAY, SourceSubscriptionId(PURCHASE_TOKEN))
        }
    }

    @Test
    fun `should accept a notification that is about no subscription of this app`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val token = """"purchaseToken":"$PURCHASE_TOKEN""""
        val notifications = listOf(
            SignedGooglePush.encodeNotification(""""testNotification":{"version":"1.0"}"""),
            SignedGooglePush.encodeNotification(""""oneTimeProductNotification":{"notificationType":1,$token}"""),
            SignedGooglePush.encodeNotification(""""subscriptionNotification":{$token}""", "com.example.other"),
            SignedGooglePush.encodeNotification(""""addedLater":1"""),
        )

        whenn()
        val results = notifications.map { fixture.sut(SignedGooglePush.signToken(), it) }

        then()
        assertTrue(results.all { it.isSuccess })
        fixture.verifyNothingRefreshed()
    }

    @Test
    fun `should log what happened without the purchase token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val log = CapturedLog(HandleGooglePlayNotificationImpl::class.java.name)
        val data = SignedGooglePush.encodeSubscriptionNotification(type = 6, PURCHASE_TOKEN)

        whenn()
        log.use { fixture.sut(SignedGooglePush.signToken(), data) }

        then()
        assertEquals(
            listOf("Google Play sent subscriptionNotification 6 for com.example.booking"),
            log.linesVisibleInProduction(),
        )
    }

    @Test
    fun `should refuse a notification Google did not send for the configured account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val data = SignedGooglePush.encodeSubscriptionNotification(type = 4, PURCHASE_TOKEN)
        val tokens = listOf(
            SignedGooglePush.signToken(email = "someone@example.com"),
            SignedGooglePush.signToken(isEmailVerified = false),
            SignedGooglePush.signToken(audience = "com.example.other"),
            SignedGooglePush.signToken(issuer = "https://accounts.example.com"),
            SignedGooglePush.signToken(expiresIn = (-1).hours),
            SignedGooglePush.signToken(key = SignedGooglePush.generateKey()),
            "not a token",
            "not.a.token",
            "",
        )

        whenn()
        val results = tokens.map { fixture.sut(it, data) }

        then()
        results.forEach { assertTrue(it.exceptionOrNull() is HandleGooglePlayNotification.Error.NotificationInvalid) }
        fixture.verifyNothingRefreshed()
    }

    @Test
    fun `should log why a token was refused without repeating the token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val log = CapturedLog(GooglePlayNotifications::class.java.name)
        val tokens = listOf(
            SignedGooglePush.signToken(audience = "com.example.other"),
            SignedGooglePush.signToken(email = "someone@example.com"),
        )

        whenn()
        log.use { tokens.forEach { fixture.sut(it, data = "") } }

        then()
        assertEquals(
            listOf(
                "Refused a Google Play notification: Expected audience does not match",
                "Refused a Google Play notification: its token belongs to another account",
            ),
            log.linesVisibleInProduction(),
        )
    }

    @Test
    fun `should refuse data that is not a notification`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val contents = listOf("not json", "[]", "{}", """{"packageName":{}}""", """{"packageName":"a","b":""")
        val payloads = contents.map { SignedGooglePush.encode(it) } + listOf("", "%%%")

        whenn()
        val results = payloads.map { fixture.sut(SignedGooglePush.signToken(), it) }

        then()
        results.forEach { assertTrue(it.exceptionOrNull() is HandleGooglePlayNotification.Error.NotificationInvalid) }
        fixture.verifyNothingRefreshed()
    }

    @Test
    fun `should ask Google to send it again when the state or Google's keys can't be read`() = runUnitTest {
        given()
        val failure = RefreshSubscription.Error.StoreUnavailable()
        val withoutState = SutFixture()
        coEvery { withoutState.refreshSubscription(any(), any()) } returns Result.failure(failure)
        val withoutKeys = SutFixture().apply { googlePlay.failsToServeKeys() }
        val data = SignedGooglePush.encodeSubscriptionNotification(type = 2, PURCHASE_TOKEN)

        whenn()
        val results = listOf(withoutState, withoutKeys).map { it.sut(SignedGooglePush.signToken(), data) }

        then()
        assertEquals(failure, results.first().exceptionOrNull())
        assertTrue(results.last().exceptionOrNull() is HandleGooglePlayNotification.Error.StoreUnavailable)
        withoutKeys.verifyNothingRefreshed()
    }

    @Test
    fun `should fail while Google Play is not connected`() = runUnitTest {
        given()
        val fixture = SutFixture(isConnected = false)
        val data = SignedGooglePush.encodeSubscriptionNotification(type = 2, PURCHASE_TOKEN)

        whenn()
        val result = fixture.sut(SignedGooglePush.signToken(), data)

        then()
        assertTrue(result.exceptionOrNull() is HandleGooglePlayNotification.Error.StoreUnavailable)
    }

    private companion object {
        const val PURCHASE_TOKEN = "purchase-token"
    }
}
