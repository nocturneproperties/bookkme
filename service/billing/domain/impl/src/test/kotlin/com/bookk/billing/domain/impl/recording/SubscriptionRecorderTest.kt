package com.bookk.billing.domain.impl.recording

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.store.StoreReading
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.billing.client.api.event.BillingEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal class SubscriptionRecorderTest {

    private class SutFixture {
        val readAt = Instant.parse("2027-01-15T10:00:00Z")
        val source = SubscriptionSource.GOOGLE_PLAY
        val sourceId = SourceSubscriptionId("token")
        val owner = SubscriptionOwner.stub()
        val tier = SubscriptionTier.stub(id = "solo")
        val current = Entitlement(tier.benefits, readAt + 7.days)
        val subscriptionDataSource = mockk<SubscriptionDataSource>(relaxUnitFun = true) {
            coEvery { getAll(owner.userId) } returns
                listOf(Subscription.stub(tierId = "solo", renews = false, periodEndsAt = readAt + 5.days))
        }
        val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource>(relaxUnitFun = true)
        val sent = mutableListOf<BillingEvent.EntitlementChanged>()
        val eventProducer = mockk<StandardEventProducer> {
            coEvery { send(capture(sent), any()) } returns Unit
        }
        val clock = mockk<Clock> { every { now() } returns readAt }
        val sut = SubscriptionRecorder(
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            Entitlements(SubscriptionTiers(listOf(tier))),
            eventProducer,
            clock,
        )

        fun stored(subscription: Subscription, readAt: Instant): StoredSubscription {
            return StoredSubscription(owner.userId, subscription, readAt)
        }
    }

    @Test
    fun `should create a subscription it sees for the first time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val state = StoreSubscription.stub(tierId = "plus", periodEndsAt = fixture.readAt + 30.days)
        val created = slot<Subscription>()

        whenn()
        fixture.sut.record(
            fixture.owner,
            fixture.source,
            fixture.sourceId,
            StoreReading.Found(state, fixture.readAt),
            stored = null,
        )

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.create(
                fixture.owner.userId,
                capture(created),
                fixture.sourceId,
                fixture.readAt,
                recoverable = false,
                awaitsAcknowledgement = false,
            )
        }
        assertEquals("plus", created.captured.tierId)
        assertEquals(fixture.source, created.captured.source)
    }

    @Test
    fun `should update a subscription it already stored under the same id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val before = Subscription.stub(source = fixture.source, tierId = "solo")
        val state = StoreSubscription.stub(tierId = "network", periodEndsAt = fixture.readAt + 30.days)
        val updated = slot<Subscription>()

        whenn()
        fixture.sut.record(
            fixture.owner,
            fixture.source,
            fixture.sourceId,
            StoreReading.Found(state, fixture.readAt),
            fixture.stored(before, fixture.readAt - 1.seconds),
        )

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.update(
                capture(updated),
                fixture.readAt,
                recoverable = false,
                awaitsAcknowledgement = false,
            )
        }
        assertEquals(before.id, updated.captured.id)
        assertEquals("network", updated.captured.tierId)
    }

    @Test
    fun `should ignore a read that started before the one it stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = fixture.stored(Subscription.stub(), fixture.readAt + 1.seconds)

        whenn()
        fixture.sut.record(
            fixture.owner,
            fixture.source,
            fixture.sourceId,
            StoreReading.Found(StoreSubscription.stub(), fixture.readAt),
            stored,
        )

        then()
        coVerify(exactly = 0) {
            fixture.subscriptionDataSource.update(any(), any(), any(), any())
        }
        assertEquals(emptyList<BillingEvent.EntitlementChanged>(), fixture.sent)
    }

    @Test
    fun `should always store when an expired subscription ended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val reported = fixture.readAt - 2.days
        val remembered = fixture.readAt - 4.days
        val refund = StoreSubscription.stub(
            status = SubscriptionStatus.EXPIRED,
            periodEndsAt = fixture.readAt + 300.days,
        )
        val lapse = refund.copy(periodEndsAt = fixture.readAt - 1.days)
        val before = Subscription.stub(status = SubscriptionStatus.EXPIRED, endedAt = remembered)
        val saved = mutableListOf<Subscription>()
        coEvery { fixture.subscriptionDataSource.create(any(), capture(saved), any(), any(), any(), any()) } returns
            Unit
        coEvery { fixture.subscriptionDataSource.update(capture(saved), any(), any(), any()) } returns Unit

        whenn()
        listOf(refund.copy(endedAt = reported), refund, lapse).forEach {
            val reading = StoreReading.Found(it, fixture.readAt)
            fixture.sut.record(fixture.owner, fixture.source, fixture.sourceId, reading, stored = null)
        }
        fixture.sut.record(
            fixture.owner,
            fixture.source,
            fixture.sourceId,
            StoreReading.Found(refund, fixture.readAt),
            fixture.stored(before, fixture.readAt - 1.days),
        )

        then()
        assertEquals(
            listOf(reported, fixture.readAt, fixture.readAt - 1.days, remembered),
            saved.map { it.endedAt },
        )
    }

    @Test
    fun `should remember that the store may still recover an expired subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val state = StoreSubscription.stub(status = SubscriptionStatus.EXPIRED, recoverable = true)
        val reading = StoreReading.Found(state, fixture.readAt)
        val stored = fixture.stored(Subscription.stub(), fixture.readAt - 1.days)

        whenn()
        listOf(null, stored).forEach {
            fixture.sut.record(fixture.owner, fixture.source, fixture.sourceId, reading, it)
        }

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.create(any(), any(), any(), any(), recoverable = true, any())
            fixture.subscriptionDataSource.update(any(), any(), recoverable = true, any())
        }
    }

    @Test
    fun `should remember that the store awaits the acknowledgement`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val reading = StoreReading.Found(StoreSubscription.stub(awaitsAcknowledgement = true), fixture.readAt)
        val stored = fixture.stored(Subscription.stub(), fixture.readAt - 1.days)

        whenn()
        listOf(null, stored).forEach {
            fixture.sut.record(fixture.owner, fixture.source, fixture.sourceId, reading, it)
        }

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.create(any(), any(), any(), any(), any(), awaitsAcknowledgement = true)
            fixture.subscriptionDataSource.update(any(), any(), any(), awaitsAcknowledgement = true)
        }
    }

    @Test
    fun `should store no end for a subscription that came back`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val before = Subscription.stub(status = SubscriptionStatus.EXPIRED, endedAt = fixture.readAt - 4.days)
        val state = StoreSubscription.stub(status = SubscriptionStatus.ACTIVE, periodEndsAt = fixture.readAt + 9.days)
        val updated = slot<Subscription>()

        whenn()
        fixture.sut.record(
            fixture.owner,
            fixture.source,
            fixture.sourceId,
            StoreReading.Found(state, fixture.readAt),
            fixture.stored(before, fixture.readAt - 1.days),
        )

        then()
        coVerify { fixture.subscriptionDataSource.update(capture(updated), any(), any(), any()) }
        assertNull(updated.captured.endedAt)
    }

    @Test
    fun `should send the new entitlement and remember it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val reading = StoreReading.Found(StoreSubscription.stub(), fixture.readAt)

        whenn()
        fixture.sut.record(fixture.owner, fixture.source, fixture.sourceId, reading, stored = null)

        then()
        val event = fixture.sent.single()
        assertEquals(fixture.owner.userId, event.userId)
        assertEquals(fixture.current, event.entitlement)
        assertEquals(fixture.readAt, event.occurredAt)
        coVerify(exactly = 1) {
            fixture.subscriptionOwnerDataSource.saveAnnounced(fixture.owner.userId, fixture.current)
        }
    }

    @Test
    fun `should stay silent when the entitlement is the announced one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.owner.copy(announced = fixture.current)
        val reading = StoreReading.Found(StoreSubscription.stub(), fixture.readAt)

        whenn()
        fixture.sut.record(owner, fixture.source, fixture.sourceId, reading, stored = null)

        then()
        assertEquals(emptyList<BillingEvent.EntitlementChanged>(), fixture.sent)
        coVerify(exactly = 0) { fixture.subscriptionOwnerDataSource.saveAnnounced(any(), any()) }
    }

    @Test
    fun `should end the plan that a plan change replaced before working out the entitlement`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val replacedId = SourceSubscriptionId("old-token")
        val old = Subscription.stub(source = fixture.source, periodEndsAt = fixture.readAt + 20.days)
        val reading = StoreReading.Found(StoreSubscription.stub(replacedSourceId = replacedId), fixture.readAt)
        coEvery { fixture.subscriptionDataSource.find(fixture.source, replacedId) } returns
            fixture.stored(old, fixture.readAt - 1.days)

        whenn()
        fixture.sut.record(fixture.owner, fixture.source, fixture.sourceId, reading, stored = null)

        then()
        val ended = old.copy(status = SubscriptionStatus.EXPIRED, renews = false, endedAt = fixture.readAt)
        coVerifyOrder {
            fixture.subscriptionDataSource.create(any(), any(), fixture.sourceId, any(), any(), any())
            fixture.subscriptionDataSource.update(
                ended,
                fixture.readAt,
                recoverable = false,
                awaitsAcknowledgement = false,
            )
            fixture.subscriptionDataSource.getAll(fixture.owner.userId)
        }
    }

    @Test
    fun `should not let an older read bring a replaced plan back`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val replacedId = SourceSubscriptionId("old-token")
        val lastRead = fixture.readAt + 1.seconds
        val reading = StoreReading.Found(StoreSubscription.stub(replacedSourceId = replacedId), fixture.readAt)
        coEvery { fixture.subscriptionDataSource.find(fixture.source, replacedId) } returns
            fixture.stored(Subscription.stub(), lastRead)

        whenn()
        fixture.sut.record(fixture.owner, fixture.source, fixture.sourceId, reading, stored = null)

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.update(any(), lastRead, recoverable = false, awaitsAcknowledgement = false)
        }
    }

    @Test
    fun `should leave a replaced plan alone when it is unknown, ended or another account's`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val replacedId = SourceSubscriptionId("old-token")
        val reading = StoreReading.Found(StoreSubscription.stub(replacedSourceId = replacedId), fixture.readAt)
        val ended = fixture.stored(Subscription.stub(status = SubscriptionStatus.EXPIRED), fixture.readAt)
        val foreign = StoredSubscription(SubscriptionOwner.stub().userId, Subscription.stub(), fixture.readAt)
        coEvery { fixture.subscriptionDataSource.find(fixture.source, replacedId) } returnsMany
            listOf(null, ended, foreign)

        whenn()
        repeat(3) {
            fixture.sut.record(fixture.owner, fixture.source, fixture.sourceId, reading, stored = null)
        }

        then()
        coVerify(exactly = 0) { fixture.subscriptionDataSource.update(any(), any(), any(), any()) }
    }
}
