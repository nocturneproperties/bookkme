package com.bookk.billing.domain.impl.appstore

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.appstore.FakeAppStore.LastTransaction
import com.bookk.billing.domain.impl.appstore.SignedAppStoreData.TRANSACTION_ID
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.operation.HandleAppStoreNotificationImpl
import com.bookk.billing.domain.impl.operation.RefreshSubscriptionImpl
import com.bookk.billing.domain.impl.recording.PurchaseAcknowledger
import com.bookk.billing.domain.impl.recording.SubscriptionBuyers
import com.bookk.billing.domain.impl.recording.SubscriptionRecorder
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.billing.client.api.event.BillingEvent
import io.mockk.coEvery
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
        val sent = mutableListOf<BillingEvent.EntitlementChanged>()
        var stored: StoredSubscription? = null

        private val sourceId = SourceSubscriptionId(TRANSACTION_ID)
        private var now = startedAt
        private var owner = SubscriptionOwner.stub()
        private val purchaseAccountId = owner.purchaseAccountId
        private val appStore = FakeAppStore()
        private val clock = mockk<Clock> { every { now() } answers { this@SutFixture.now } }
        private val servers = AppStoreServers(
            AppStoreTestSettings.create(),
            SignedAppStoreData.ROOT_CERTIFICATE,
            appStore.httpClient,
        )
        private val subscriptionDataSource = mockk<SubscriptionDataSource> {
            coEvery { find(SubscriptionSource.APP_STORE, sourceId) } answers { stored }
            coEvery { getAll(any()) } answers { listOfNotNull(stored?.subscription) }
            coEvery { create(any(), any(), sourceId, any(), any(), any()) } answers { store(secondArg(), arg(3)) }
            coEvery { update(any(), any(), any(), any()) } answers { store(firstArg(), secondArg()) }
        }
        private val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource> {
            coEvery { findUserId(purchaseAccountId) } answers { owner.userId }
            coEvery { getForUpdate(any()) } answers { owner }
            coEvery { saveAnnounced(any(), any()) } answers { owner = owner.copy(announced = secondArg()) }
        }
        private val eventProducer = mockk<StandardEventProducer> {
            coEvery { send(capture(sent), any()) } returns Unit
        }
        private val recorder = SubscriptionRecorder(
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            Entitlements(SubscriptionTiers.offered()),
            eventProducer,
            clock,
        )
        private val stores =
            SubscriptionStores(listOf(AppStoreSubscriptionStore(servers, SubscriptionTiers.offered())), clock)
        private val transactionManager = mockk<TransactionManager>().apply { mockTransaction() }
        private val refreshSubscription = RefreshSubscriptionImpl(
            stores,
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            SubscriptionBuyers(subscriptionDataSource, subscriptionOwnerDataSource),
            recorder,
            PurchaseAcknowledger(stores, subscriptionDataSource, transactionManager),
            transactionManager,
        )
        private val sut = HandleAppStoreNotificationImpl(servers, refreshSubscription)

        fun appStoreHolds(
            status: Int,
            transaction: Map<String, Any> = emptyMap(),
            renewalInfo: Map<String, Any> = emptyMap(),
        ) {
            val current = mapOf(
                "expiresDate" to periodEndsAt.toEpochMilliseconds(),
                "appAccountToken" to "$purchaseAccountId",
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
            return requireNotNull(stored).subscription
        }

        private fun store(subscription: Subscription, readAt: Instant) {
            stored = StoredSubscription(owner.userId, subscription, readAt)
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
