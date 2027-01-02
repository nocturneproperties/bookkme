package com.bookk.billing.domain.impl.googleplay

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.impl.operation.HandleGooglePlayNotificationImpl
import com.bookk.billing.domain.impl.recording.InMemoryBilling
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class GooglePlayNotificationOutcomesTest {

    private class SutFixture {
        val periodEndsAt = Instant.parse("2027-02-15T10:00:00Z")
        val googlePlay = FakeGooglePlay()

        private var now = periodEndsAt - 30.days
        private val settings = GooglePlayTestSettings.create()
        private val billing = InMemoryBilling(
            GooglePlaySubscriptionStore(
                GooglePlayServer(settings, googlePlay.httpTransport),
                SubscriptionTiers.offered(),
            ),
            mockk<Clock> { every { now() } answers { this@SutFixture.now } },
        )
        private val sut = HandleGooglePlayNotificationImpl(
            GooglePlayNotifications(settings, googlePlay.httpTransport),
            billing.refreshSubscription,
        )
        private val held = mutableMapOf<String, String>()

        val sent = billing.sent

        fun holds(
            state: String,
            token: String = TOKEN,
            expiresAt: Instant = periodEndsAt,
            productId: String = "online_booking_salon",
            renews: Boolean = true,
            extra: String = "",
        ) {
            val lineItem = """{"productId":"$productId","expiryTime":"$expiresAt",""" +
                """"autoRenewingPlan":{"autoRenewEnabled":$renews},"offerDetails":{"basePlanId":"monthly"}}"""
            val account = """{"obfuscatedExternalAccountId":"${billing.purchaseAccountId}"}"""
            held[token] = """{"subscriptionState":"SUBSCRIPTION_STATE_$state","lineItems":[$lineItem],""" +
                """"externalAccountIdentifiers":$account$extra}"""
            googlePlay.holds(held)
        }

        suspend fun sends(type: Int, token: String = TOKEN) {
            now += 1.minutes
            val data = SignedGooglePush.encodeSubscriptionNotification(type, token)
            sut(SignedGooglePush.signToken(), data).getOrThrow()
        }

        suspend fun subscribed() {
            holds("ACTIVE")
            sends(PURCHASED)
        }

        fun subscription(token: String = TOKEN): Subscription {
            return billing.subscription(SourceSubscriptionId(token))
        }

        fun hasAccess(): Boolean {
            return sent.last().entitlement.benefits.features.isNotEmpty()
        }
    }

    @Test
    fun `should record and acknowledge a new subscription before the app sends the purchase`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.holds("ACTIVE", extra = ""","acknowledgementState":"ACKNOWLEDGEMENT_STATE_PENDING"""")

        whenn()
        fixture.sends(PURCHASED)

        then()
        assertEquals(SubscriptionStatus.ACTIVE, fixture.subscription().status)
        assertEquals("salon", fixture.subscription().tierId)
        assertTrue(fixture.hasAccess())
        assertTrue(fixture.googlePlay.requests.last().url.endsWith("$TOKEN:acknowledge"))
    }

    @Test
    fun `should extend the subscription when it renews`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val nextEnd = fixture.periodEndsAt + 30.days
        fixture.holds("ACTIVE", expiresAt = nextEnd)

        whenn()
        fixture.sends(RENEWED)

        then()
        assertEquals(nextEnd, fixture.subscription().periodEndsAt)
        assertEquals(2, fixture.sent.size)
    }

    @Test
    fun `should keep access in the grace period, end it on hold and give it back on recovery`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val graceEndsAt = fixture.periodEndsAt + 7.days

        whenn()
        fixture.holds("IN_GRACE_PERIOD", expiresAt = graceEndsAt)
        fixture.sends(IN_GRACE_PERIOD)
        val inGrace = fixture.subscription()
        val hadAccessInGrace = fixture.hasAccess()
        fixture.holds("ON_HOLD", expiresAt = graceEndsAt)
        fixture.sends(ON_HOLD)
        val onHold = fixture.subscription()
        val hadAccessOnHold = fixture.hasAccess()
        fixture.holds("ACTIVE", expiresAt = graceEndsAt + 30.days)
        fixture.sends(RECOVERED)

        then()
        assertEquals(SubscriptionStatus.GRACE, inGrace.status)
        assertEquals(graceEndsAt, inGrace.graceEndsAt)
        assertTrue(hadAccessInGrace)
        assertEquals(SubscriptionStatus.EXPIRED, onHold.status)
        assertFalse(hadAccessOnHold)
        assertEquals(SubscriptionStatus.ACTIVE, fixture.subscription().status)
        assertNull(fixture.subscription().endedAt)
        assertTrue(fixture.hasAccess())
    }

    @Test
    fun `should keep access after a cancellation until the period ends and follow a restart`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()

        whenn()
        fixture.holds("CANCELED", renews = false)
        fixture.sends(CANCELED)
        val cancelled = fixture.subscription()
        fixture.holds("ACTIVE")
        fixture.sends(RESTARTED)

        then()
        assertEquals(SubscriptionStatus.ACTIVE, cancelled.status)
        assertEquals(listOf(false, true), listOf(cancelled.renews, fixture.subscription().renews))
        assertTrue(fixture.hasAccess())
    }

    @Test
    fun `should end access when the subscription is paused, expires or is revoked`() = runUnitTest {
        given()
        val endings = listOf(PAUSED to "PAUSED", EXPIRED to "EXPIRED", REVOKED to "EXPIRED")
        val fixtures = endings.associateWith { SutFixture() }
        fixtures.values.forEach { it.subscribed() }

        whenn()
        fixtures.forEach { (ending, fixture) ->
            val (type, state) = ending
            fixture.holds(state, renews = false)
            fixture.sends(type)
        }

        then()
        fixtures.values.forEach {
            assertEquals(SubscriptionStatus.EXPIRED, it.subscription().status)
            assertFalse(it.hasAccess())
        }
    }

    @Test
    fun `should have one active subscription after a tier change in whatever order Google tells`() = runUnitTest {
        given()
        val orders = listOf(
            listOf(PURCHASED to NEW_TOKEN, EXPIRED to TOKEN),
            listOf(EXPIRED to TOKEN, PURCHASED to NEW_TOKEN),
        )
        val fixtures = orders.associateWith { SutFixture() }
        fixtures.values.forEach { it.subscribed() }

        whenn()
        fixtures.forEach { (order, fixture) ->
            fixture.holds("CANCELED", extra = ""","canceledStateContext":{"replacementCancellation":{}}""")
            fixture.holds(
                "ACTIVE",
                NEW_TOKEN,
                productId = "online_booking_max",
                extra = ""","linkedPurchaseToken":"$TOKEN"""",
            )
            order.forEach { (type, token) -> fixture.sends(type, token) }
        }

        then()
        fixtures.values.forEach {
            assertEquals(SubscriptionStatus.EXPIRED, it.subscription(TOKEN).status)
            assertEquals(SubscriptionStatus.ACTIVE, it.subscription(NEW_TOKEN).status)
            assertEquals(20, it.sent.last().entitlement.benefits.maxBusinesses)
        }
    }

    @Test
    fun `should change nothing when Google repeats a notification`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val before = fixture.subscription()

        whenn()
        repeat(3) { fixture.sends(PURCHASED) }

        then()
        assertEquals(before, fixture.subscription())
        assertEquals(1, fixture.sent.size)
    }

    @Test
    fun `should keep the current state when older notifications come late`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        fixture.holds("ACTIVE", expiresAt = fixture.periodEndsAt + 30.days)
        fixture.sends(RECOVERED)
        val recovered = fixture.subscription()

        whenn()
        listOf(IN_GRACE_PERIOD, ON_HOLD, EXPIRED).forEach { fixture.sends(it) }

        then()
        assertEquals(recovered, fixture.subscription())
        assertEquals(2, fixture.sent.size)
    }

    private companion object {
        const val TOKEN = "purchase-token"
        const val NEW_TOKEN = "new-purchase-token"
        const val RECOVERED = 1
        const val RENEWED = 2
        const val CANCELED = 3
        const val PURCHASED = 4
        const val ON_HOLD = 5
        const val IN_GRACE_PERIOD = 6
        const val RESTARTED = 7
        const val PAUSED = 10
        const val REVOKED = 12
        const val EXPIRED = 13
    }
}
