package com.bookk.billing.domain.impl.googleplay

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.StoreReadError
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GooglePlaySubscriptionStoreTest {

    private class SutFixture {
        val purchaseAccountId = Uuid.random()
        val expiresAt = Instant.parse("2027-02-15T10:00:00Z")
        val sourceId = SourceSubscriptionId(PURCHASE_TOKEN)
        val googlePlay = FakeGooglePlay()
        val sut = GooglePlaySubscriptionStore(
            GooglePlayServer(GooglePlayTestSettings.create(), googlePlay.httpTransport),
            SubscriptionTiers.offered(),
        )

        fun subscription(
            state: String = "SUBSCRIPTION_STATE_ACTIVE",
            lineItems: List<String> = listOf(lineItem()),
            identifiers: String = """"externalAccountIdentifiers":${accountId(purchaseAccountId)}""",
        ): String {
            return """{"subscriptionState":"$state","lineItems":$lineItems,$identifiers}"""
        }

        fun lineItem(
            productId: String = "online_booking_salon",
            basePlanId: String = "yearly",
            expiryTime: Instant? = expiresAt,
            autoRenewEnabled: Boolean = true,
            offerPhase: String = "basePrice",
        ): String {
            val expiry = expiryTime?.let { """"expiryTime":"$it",""" }.orEmpty()
            return """{"productId":"$productId",$expiry"autoRenewingPlan":{"autoRenewEnabled":$autoRenewEnabled},""" +
                """"offerDetails":{"basePlanId":"$basePlanId"},"offerPhase":{"$offerPhase":{}}}"""
        }

        fun accountId(id: Any): String {
            return """{"obfuscatedExternalAccountId":"$id"}"""
        }

        suspend fun readState(state: String): StoreSubscription? {
            googlePlay.answersWith(subscription(state))
            return sut.read(sourceId).getOrThrow()
        }
    }

    @Test
    fun `should read an active subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.googlePlay.answersWith(fixture.subscription())

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        val expected = StoreSubscription(
            purchaseAccountId = fixture.purchaseAccountId,
            tierId = "salon",
            period = SubscriptionPeriod.YEARLY,
            status = SubscriptionStatus.ACTIVE,
            trial = false,
            renews = true,
            periodEndsAt = fixture.expiresAt,
            graceEndsAt = null,
            endedAt = null,
            recoverable = false,
            replacedSourceId = null,
            awaitsAcknowledgement = false,
        )
        assertEquals(SubscriptionSource.GOOGLE_PLAY, fixture.sut.source)
        assertEquals(expected, state)
    }

    @Test
    fun `should ask for the token in the configured app, signed in, with a timeout`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.googlePlay.answersWith(fixture.subscription())

        whenn()
        fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        val request = fixture.googlePlay.requests.single()
        val path = "applications/com.example.booking/purchases/subscriptionsv2/tokens/$PURCHASE_TOKEN"
        assertEquals("GET", request.method)
        assertEquals("https://androidpublisher.googleapis.com/androidpublisher/v3/$path", request.url)
        assertEquals("Bearer test-access", request.authorization)
        assertEquals(10_000 to 10_000, request.connectTimeout to request.readTimeout)
    }

    @Test
    fun `should call only the free trial phase a trial`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val trials = listOf("freeTrial", "introductoryPrice", "prorationPeriod", "basePrice").map { phase ->
            val item = fixture.lineItem(offerPhase = phase)
            fixture.googlePlay.answersWith(fixture.subscription(lineItems = listOf(item)))
            fixture.sut.read(fixture.sourceId).getOrThrow()?.trial
        }

        then()
        assertEquals(listOf(true, false, false, false), trials)
    }

    @Test
    fun `should keep a cancelled subscription active without renewal`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val item = fixture.lineItem(autoRenewEnabled = false)
        fixture.googlePlay.answersWith(fixture.subscription("SUBSCRIPTION_STATE_CANCELED", listOf(item)))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals(SubscriptionStatus.ACTIVE, state?.status)
        assertEquals(false, state?.renews)
    }

    @Test
    fun `should keep a subscription in grace until the expiry Google Play extends`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val state = fixture.readState("SUBSCRIPTION_STATE_IN_GRACE_PERIOD")

        then()
        assertEquals(SubscriptionStatus.GRACE, state?.status)
        assertEquals(fixture.expiresAt, state?.graceEndsAt)
    }

    @Test
    fun `should give no access on hold or paused but keep asking about it`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val states = listOf("SUBSCRIPTION_STATE_ON_HOLD", "SUBSCRIPTION_STATE_PAUSED").map { fixture.readState(it) }

        then()
        states.forEach {
            assertEquals(SubscriptionStatus.EXPIRED, it?.status)
            assertEquals(true, it?.recoverable)
        }
    }

    @Test
    fun `should end an expired, replaced or revoked subscription for good`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val state = fixture.readState("SUBSCRIPTION_STATE_EXPIRED")

        then()
        assertEquals(SubscriptionStatus.EXPIRED, state?.status)
        assertEquals(false, state?.recoverable)
        assertNull(state?.endedAt)
    }

    @Test
    fun `should tell a pending payment from one that was cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val unpaidItems = listOf(fixture.lineItem(expiryTime = null))

        whenn()
        val (pending, cancelled) = listOf(
            "SUBSCRIPTION_STATE_PENDING",
            "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED",
        ).map {
            fixture.googlePlay.answersWith(fixture.subscription(it, unpaidItems))
            fixture.sut.read(fixture.sourceId)
        }

        then()
        assertTrue(pending.exceptionOrNull() is StoreReadError.PurchasePending)
        assertTrue(cancelled.isSuccess)
        assertNull(cancelled.getOrThrow())
    }

    @Test
    fun `should name the purchase a plan change replaced`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val replaced = """"linkedPurchaseToken":"old-token""""
        fixture.googlePlay.answersWith(fixture.subscription(identifiers = replaced))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals(SourceSubscriptionId("old-token"), state?.replacedSourceId)
    }

    @Test
    fun `should give no access through a purchase that was replaced, even before it expires`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val replaced = """"canceledStateContext":{"replacementCancellation":{}}"""
        fixture.googlePlay.answersWith(
            fixture.subscription("SUBSCRIPTION_STATE_CANCELED", identifiers = replaced),
        )

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals(SubscriptionStatus.EXPIRED, state?.status)
    }

    @Test
    fun `should not let a token change which address is asked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.googlePlay.answersWith(fixture.subscription())

        whenn()
        fixture.sut.read(SourceSubscriptionId("../other?a=b#c")).getOrThrow()

        then()
        val path = fixture.googlePlay.requests.single().url.substringAfter("/tokens/")
        assertEquals("..%2Fother%3Fa=b%23c", path)
    }

    @Test
    fun `should keep the current plan, still renewing, until a scheduled change takes over`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val current = fixture.lineItem(productId = "online_booking_plus", autoRenewEnabled = false)
        val next = fixture.lineItem(productId = "online_booking_one", basePlanId = "monthly", expiryTime = null)
        fixture.googlePlay.answersWith(fixture.subscription(lineItems = listOf(next, current)))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals("plus", state?.tierId)
        assertEquals(SubscriptionPeriod.YEARLY, state?.period)
        assertEquals(fixture.expiresAt, state?.periodEndsAt)
        assertEquals(true, state?.renews)
    }

    @Test
    fun `should follow the plan that ends last when a change has taken over`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val past = fixture.lineItem(productId = "online_booking_plus", expiryTime = fixture.expiresAt - 30.days)
        val current = fixture.lineItem(productId = "online_booking_one", basePlanId = "monthly")
        fixture.googlePlay.answersWith(fixture.subscription(lineItems = listOf(past, current)))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals("solo", state?.tierId)
        assertEquals(fixture.expiresAt, state?.periodEndsAt)
    }

    @Test
    fun `should name the account of the expired subscription when it was renewed in Google Play`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val accountId = fixture.accountId(fixture.purchaseAccountId)
        val context = """"outOfAppPurchaseContext":{"expiredExternalAccountIdentifiers":$accountId}"""
        fixture.googlePlay.answersWith(fixture.subscription(identifiers = context))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals(fixture.purchaseAccountId, state?.purchaseAccountId)
    }

    @Test
    fun `should name no account when the purchase has none or one that is not ours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val foreign = """"externalAccountIdentifiers":${fixture.accountId("someone")}"""
        val none = """"externalAccountIdentifiers":{}"""

        whenn()
        val accounts = listOf(foreign, none).map {
            fixture.googlePlay.answersWith(fixture.subscription(identifiers = it))
            fixture.sut.read(fixture.sourceId).getOrThrow()?.purchaseAccountId
        }

        then()
        assertEquals(listOf(null, null), accounts)
    }

    @Test
    fun `should not know a token Google Play does not accept for the app`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val refusals = listOf(
            400 to "invalid",
            400 to "purchaseTokenDoesNotMatchPackageName",
            404 to "purchaseTokenNotFound",
            410 to "subscriptionPurchaseNoLongerAvailable",
        )

        whenn()
        val results = refusals.map { (status, reason) ->
            fixture.googlePlay.refusesWith(status, reason)
            fixture.sut.read(fixture.sourceId)
        }

        then()
        results.forEach {
            assertTrue(it.isSuccess)
            assertNull(it.getOrThrow())
        }
    }

    @Test
    fun `should fail and log the reason without the token when Google Play refuses the server`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val log = CapturedLog(GooglePlayServer::class.java.name)
        val refusals = listOf(403 to "permissionDenied", 404 to "applicationNotFound", 500 to "backendError")

        whenn()
        val results = log.use {
            refusals.map { (status, reason) ->
                fixture.googlePlay.refusesWith(status, reason)
                fixture.sut.read(fixture.sourceId)
            }
        }

        then()
        assertTrue(results.all { it.isFailure })
        val lines = log.linesVisibleInProduction()
        assertEquals("Google Play refused a request with HTTP 403, reason permissionDenied", lines.first())
        assertEquals(3, lines.size)
        assertFalse(lines.any { PURCHASE_TOKEN in it })
    }

    @Test
    fun `should fail when no tier is sold as the product or its base plan`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val items = listOf(
            fixture.lineItem(productId = "online_booking_studio"),
            fixture.lineItem(basePlanId = "weekly"),
        )

        whenn()
        val results = items.map {
            fixture.googlePlay.answersWith(fixture.subscription(lineItems = listOf(it)))
            fixture.sut.read(fixture.sourceId)
        }

        then()
        assertTrue(results.all { it.exceptionOrNull() is StoreReadError.ProductUnknown })
    }

    @Test
    fun `should fail on a state it does not know`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.googlePlay.answersWith(fixture.subscription("SUBSCRIPTION_STATE_FROZEN"))

        whenn()
        val result = fixture.sut.read(fixture.sourceId)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should await acknowledgement only while a paid subscription has none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val purchases = listOf(
            "SUBSCRIPTION_STATE_ACTIVE" to "ACKNOWLEDGEMENT_STATE_PENDING",
            "SUBSCRIPTION_STATE_ACTIVE" to "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
            "SUBSCRIPTION_STATE_EXPIRED" to "ACKNOWLEDGEMENT_STATE_PENDING",
        )

        whenn()
        val awaits = purchases.map { (state, acknowledgement) ->
            val field = """"acknowledgementState":"$acknowledgement""""
            fixture.googlePlay.answersWith(fixture.subscription(state, identifiers = field))
            fixture.sut.read(fixture.sourceId).getOrThrow()?.awaitsAcknowledgement
        }

        then()
        assertEquals(listOf(true, false, false), awaits)
    }

    @Test
    fun `should acknowledge a purchase of the tier's product`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut.acknowledge(fixture.sourceId, StoreSubscription.stub(tierId = "salon"))

        then()
        assertTrue(result.isSuccess)
        val request = fixture.googlePlay.requests.single()
        val path = "purchases/subscriptions/online_booking_salon/tokens/$PURCHASE_TOKEN:acknowledge"
        assertEquals("POST", request.method)
        assertEquals(path, request.url.substringAfter("applications/com.example.booking/"))
        assertEquals("Bearer test-access", request.authorization)
    }

    @Test
    fun `should fail and log without the token when Google Play refuses the acknowledgement`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val log = CapturedLog(GooglePlayServer::class.java.name)
        fixture.googlePlay.refusesAcknowledgementWith(503)

        whenn()
        val result = log.use { fixture.sut.acknowledge(fixture.sourceId, StoreSubscription.stub()) }

        then()
        assertTrue(result.isFailure)
        val line = log.linesVisibleInProduction().single()
        assertTrue("HTTP 503" in line)
        assertFalse(PURCHASE_TOKEN in line)
    }

    private companion object {
        const val PURCHASE_TOKEN = "purchase-token"
    }
}
