package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Benefits
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.impl.BillingSettings
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetEntitlementImplTest {

    private class SutFixture(connectedSources: Set<SubscriptionSource> = setOf(SubscriptionSource.APP_STORE)) {
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val userId = Uuid.random()
        val tier = SubscriptionTier.stub()
        val subscriptionDataSource = mockk<SubscriptionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val clock = mockk<Clock> { every { now() } returns now }
        val sut = GetEntitlementImpl(
            subscriptionDataSource,
            Entitlements(SubscriptionTiers(listOf(tier))),
            BillingSettings(connectedSources),
            transactionManager,
            clock,
        )
    }

    @Test
    fun `should return what the owner's subscription gives now`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subscription = Subscription.stub(renews = false, periodEndsAt = fixture.now + 4.days)
        coEvery { fixture.subscriptionDataSource.getAll(fixture.userId) } returns listOf(subscription)
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        assertEquals(Entitlement(true, fixture.tier.benefits, fixture.now + 4.days), result.getOrThrow())
    }

    @Test
    fun `should return nothing for a user without a subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.subscriptionDataSource.getAll(fixture.userId) } returns emptyList()
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        assertEquals(Entitlement.NONE, result.getOrThrow())
    }

    @Test
    fun `should entitle everyone to everything without reading the database when no store is connected`() =
        runUnitTest {
            given()
            val fixture = SutFixture(connectedSources = emptySet())

            whenn()
            val result = fixture.sut(fixture.userId)

            then()
            val everything = Benefits(listOf("online_booking"), maxBusinesses = null, maxEmployees = null)
            assertEquals(Entitlement(false, everything, until = null), result.getOrThrow())
            coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
        }
}
