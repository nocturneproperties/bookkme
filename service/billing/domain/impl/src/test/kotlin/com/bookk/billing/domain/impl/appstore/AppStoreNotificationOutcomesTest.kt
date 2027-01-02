package com.bookk.billing.domain.impl.appstore

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.impl.appstore.FakeAppStore.LastTransaction
import com.bookk.billing.domain.impl.appstore.SignedAppStoreData.TRANSACTION_ID
import com.bookk.billing.domain.impl.operation.HandleAppStoreNotificationImpl
import com.bookk.billing.domain.impl.recording.InMemoryBilling
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class AppStoreNotificationOutcomesTest {

    private class SutFixture {
        val startedAt = Instant.parse("2027-01-15T10:00:00Z")
        val periodEndsAt = startedAt + 30.days

        private var now = startedAt
        private val appStore = FakeAppStore()
        private val servers = AppStoreServers(
            AppStoreTestSettings.create(),
            SignedAppStoreData.ROOT_CERTIFICATE,
            appStore.httpClient,
        )
        private val billing = InMemoryBilling(
            AppStoreSubscriptionStore(servers, SubscriptionTiers.offered()),
            mockk<Clock> { every { now() } answers { this@SutFixture.now } },
        )
        private val sut = HandleAppStoreNotificationImpl(servers, billing.refreshSubscription)

        val sent = billing.sent

        fun appStoreHolds(
            status: Int,
            transaction: Map<String, Any> = emptyMap(),
            renewalInfo: Map<String, Any> = emptyMap(),
        ) {
            val current = mapOf(
                "expiresDate" to periodEndsAt.toEpochMilliseconds(),
                "appAccountToken" to "${billing.purchaseAccountId}",
            )
            val lastTransaction = LastTransaction(
                TRANSACTION_ID,
                status,
                SignedAppStoreData.signTransaction(current + transaction),
                SignedAppStoreData.signRenewalInfo(renewalInfo),
            )
            appStore.answersWith(listOf(lastTransaction))
        }

        suspend fun appStoreSends(type: String, subtype: String? = null) {
            now += 1.minutes
            val data = mapOf("signedTransactionInfo" to SignedAppStoreData.signTransaction())
            sut(SignedAppStoreData.signNotification(type, data, subtype)).getOrThrow()
        }

        suspend fun subscribed() {
            appStoreHolds(ACTIVE)
            appStoreSends("SUBSCRIBED", "INITIAL_BUY")
        }

        fun subscription(): Subscription {
            return billing.subscription(SourceSubscriptionId(TRANSACTION_ID))
        }
    }

    @Test
    fun `should record a new subscription before the app sends the purchase`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.subscribed()

        then()
        assertEquals(SubscriptionStatus.ACTIVE, fixture.subscription().status)
        assertEquals("salon", fixture.subscription().tierId)
        assertEquals(1, fixture.sent.size)
    }

    @Test
    fun `should extend the subscription when it renews`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val nextEnd = fixture.periodEndsAt + 365.days
        fixture.appStoreHolds(ACTIVE, transaction = mapOf("expiresDate" to nextEnd.toEpochMilliseconds()))

        whenn()
        fixture.appStoreSends("DID_RENEW")

        then()
        assertEquals(nextEnd, fixture.subscription().periodEndsAt)
        assertEquals(2, fixture.sent.size)
    }

    @Test
    fun `should keep access in the grace period and end it when the payment still fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val graceEndsAt = fixture.periodEndsAt + 16.days
        val grace = mapOf("gracePeriodExpiresDate" to graceEndsAt.toEpochMilliseconds())

        whenn()
        fixture.appStoreHolds(BILLING_GRACE_PERIOD, renewalInfo = grace)
        fixture.appStoreSends("DID_FAIL_TO_RENEW", "GRACE_PERIOD")
        val inGrace = fixture.subscription()
        fixture.appStoreHolds(BILLING_RETRY, renewalInfo = grace)
        fixture.appStoreSends("GRACE_PERIOD_EXPIRED")
        val afterGrace = fixture.subscription()

        then()
        assertEquals(SubscriptionStatus.GRACE, inGrace.status)
        assertEquals(graceEndsAt, inGrace.graceEndsAt)
        assertEquals(SubscriptionStatus.EXPIRED, afterGrace.status)
        assertEquals(graceEndsAt, afterGrace.endedAt)
        assertTrue(fixture.sent.last().entitlement.benefits.features.isEmpty())
    }

    @Test
    fun `should give access back when a failed payment goes through later`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        fixture.appStoreHolds(BILLING_RETRY)
        fixture.appStoreSends("DID_FAIL_TO_RENEW")
        fixture.appStoreHolds(ACTIVE)

        whenn()
        fixture.appStoreSends("DID_RENEW", "BILLING_RECOVERY")

        then()
        assertEquals(SubscriptionStatus.ACTIVE, fixture.subscription().status)
        assertNull(fixture.subscription().endedAt)
        assertTrue(fixture.sent.last().entitlement.benefits.features.isNotEmpty())
    }

    @Test
    fun `should end the subscription when it expires`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        fixture.appStoreHolds(EXPIRED, renewalInfo = mapOf("autoRenewStatus" to 0))

        whenn()
        fixture.appStoreSends("EXPIRED", "VOLUNTARY")

        then()
        assertEquals(SubscriptionStatus.EXPIRED, fixture.subscription().status)
        assertEquals(fixture.periodEndsAt, fixture.subscription().endedAt)
        assertTrue(fixture.sent.last().entitlement.benefits.features.isEmpty())
    }

    @Test
    fun `should move the same subscription to another tier and period`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val before = fixture.subscription()
        fixture.appStoreHolds(ACTIVE, transaction = mapOf("productId" to "online_booking_max.monthly"))

        whenn()
        fixture.appStoreSends("DID_CHANGE_RENEWAL_PREF", "UPGRADE")

        then()
        assertEquals(before.id, fixture.subscription().id)
        assertEquals("network", fixture.subscription().tierId)
        assertEquals(20, fixture.sent.last().entitlement.benefits.maxBusinesses)
    }

    @Test
    fun `should keep the tier until the period ends when the owner picks a smaller one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val next = mapOf("autoRenewProductId" to "online_booking_one.monthly")
        fixture.appStoreHolds(ACTIVE, renewalInfo = next)

        whenn()
        fixture.appStoreSends("DID_CHANGE_RENEWAL_PREF", "DOWNGRADE")

        then()
        assertEquals("salon", fixture.subscription().tierId)
        assertEquals(1, fixture.sent.size)
    }

    @Test
    fun `should follow the renewal being turned off and on again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()

        whenn()
        fixture.appStoreHolds(ACTIVE, renewalInfo = mapOf("autoRenewStatus" to 0))
        fixture.appStoreSends("DID_CHANGE_RENEWAL_STATUS", "AUTO_RENEW_DISABLED")
        val cancelled = fixture.subscription()
        fixture.appStoreHolds(ACTIVE)
        fixture.appStoreSends("DID_CHANGE_RENEWAL_STATUS", "AUTO_RENEW_ENABLED")

        then()
        assertEquals(SubscriptionStatus.ACTIVE, cancelled.status)
        assertEquals(listOf(false, true), listOf(cancelled.renews, fixture.subscription().renews))
    }

    @Test
    fun `should end access at once when Apple refunds or revokes the purchase`() = runUnitTest {
        given()
        val fixtures = listOf("REFUND", "REVOKE").associateWith { SutFixture() }
        fixtures.values.forEach { it.subscribed() }

        whenn()
        fixtures.forEach { (type, fixture) ->
            val refundedAt = fixture.startedAt + 3.days
            val refund = mapOf("revocationDate" to refundedAt.toEpochMilliseconds())
            fixture.appStoreHolds(REVOKED, transaction = refund)
            fixture.appStoreSends(type)
        }

        then()
        fixtures.values.forEach {
            assertEquals(SubscriptionStatus.EXPIRED, it.subscription().status)
            assertEquals(it.startedAt + 3.days, it.subscription().endedAt)
            assertTrue(it.sent.last().entitlement.benefits.features.isEmpty())
        }
    }

    @Test
    fun `should change nothing when Apple repeats a notification`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val before = fixture.subscription()

        whenn()
        repeat(3) { fixture.appStoreSends("SUBSCRIBED", "INITIAL_BUY") }

        then()
        assertEquals(before, fixture.subscription())
        assertEquals(1, fixture.sent.size)
    }

    @Test
    fun `should keep the current state when an older notification comes late`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribed()
        val nextEnd = fixture.periodEndsAt + 365.days
        fixture.appStoreHolds(ACTIVE, transaction = mapOf("expiresDate" to nextEnd.toEpochMilliseconds()))
        fixture.appStoreSends("DID_RENEW", "BILLING_RECOVERY")
        val renewed = fixture.subscription()

        whenn()
        fixture.appStoreSends("DID_FAIL_TO_RENEW", "GRACE_PERIOD")
        fixture.appStoreSends("EXPIRED", "BILLING_RETRY")

        then()
        assertEquals(renewed, fixture.subscription())
        assertEquals(2, fixture.sent.size)
    }

    private companion object {
        const val ACTIVE = 1
        const val EXPIRED = 2
        const val BILLING_RETRY = 3
        const val BILLING_GRACE_PERIOD = 4
        const val REVOKED = 5
    }
}
