package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AnnounceEndedEntitlementsImplTest {

    private class SutFixture {
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val tier = SubscriptionTier.stub(id = "solo")
        val userIds = List(2) { Uuid.random() }
        val subscriptionDataSource = mockk<SubscriptionDataSource> {
            coEvery { getAllOf(any()) } returns emptyMap()
        }
        val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource> {
            coEvery { getUserIdsWithEndedEntitlement(now, any()) } returns userIds
            coEvery { replaceEndedEntitlement(any(), any(), now) } returns true
        }
        val sent = mutableListOf<BillingEvent.EntitlementChanged>()
        val eventProducer = mockk<StandardEventProducer> {
            coEvery { send(capture(sent), any()) } returns Unit
        }
        val transactionManager = mockk<TransactionManager>()
        val clock = mockk<Clock> { every { now() } returns now }
        val sut = AnnounceEndedEntitlementsImpl(
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            Entitlements(SubscriptionTiers(listOf(tier))),
            eventProducer,
            transactionManager,
            clock,
        )
    }

    @Test
    fun `should announce the change of every owner whose entitlement ran out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertEquals(fixture.userIds, fixture.sent.map { it.userId })
        assertEquals(setOf(Entitlement.NONE), fixture.sent.map { it.entitlement }.toSet())
        assertEquals(setOf(fixture.now), fixture.sent.map { it.occurredAt }.toSet())
    }

    @Test
    fun `should end the transaction that reads before a second one saves the whole batch`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()

        whenn()
        fixture.sut()

        then()
        coVerifyOrder {
            fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any())
            fixture.subscriptionOwnerDataSource.getUserIdsWithEndedEntitlement(fixture.now, any())
            fixture.subscriptionDataSource.getAllOf(fixture.userIds)
            fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any())
            fixture.userIds.forEach {
                fixture.subscriptionOwnerDataSource.replaceEndedEntitlement(it, Entitlement.NONE, fixture.now)
            }
        }
        coVerify(exactly = 2) {
            fixture.transactionManager.transaction<Any>(any<TransactionIsolation>(), any())
        }
    }

    @Test
    fun `should send nothing about an owner who bought or was erased between the transactions`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val (changed, ended) = fixture.userIds
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionOwnerDataSource.replaceEndedEntitlement(changed, any(), any()) } returns false

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf(ended), fixture.sent.map { it.userId })
    }

    @Test
    fun `should open no second transaction when nobody's entitlement ran out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionOwnerDataSource.getUserIdsWithEndedEntitlement(any(), any()) } returns
            emptyList()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.transactionManager.transaction<Any>(any<TransactionIsolation>(), any())
        }
    }

    @Test
    fun `should announce the smaller subscription that continues`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val until = fixture.now + 5.days
        val continuing = Subscription.stub(tierId = "solo", renews = false, periodEndsAt = until)
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionDataSource.getAllOf(any()) } returns
            mapOf(fixture.userIds.first() to listOf(continuing))

        whenn()
        fixture.sut()

        then()
        val expected = Entitlement(fixture.tier.benefits, until + 2.days)
        assertEquals(listOf(expected, Entitlement.NONE), fixture.sent.map { it.entitlement })
    }

    @Test
    fun `should work in batches until nobody is left`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionOwnerDataSource.getUserIdsWithEndedEntitlement(any(), any()) } answers {
            List(secondArg()) { Uuid.random() }
        } andThen fixture.userIds

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertEquals(102, fixture.sent.size)
        coVerify(exactly = 4) {
            fixture.transactionManager.transaction<Any>(any<TransactionIsolation>(), any())
        }
    }

    @Test
    fun `should stop and report the failure when a batch fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = IllegalStateException()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.subscriptionDataSource.getAllOf(any()) } throws error

        whenn()
        val result = fixture.sut()

        then()
        assertSame(error, result.exceptionOrNull())
        assertEquals(emptyList<BillingEvent.EntitlementChanged>(), fixture.sent)
    }
}
