package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Benefits
import com.bookk.billing.domain.api.entity.BillingFeatureFlag
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.datasource.SubscriptionDataSource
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
import library.featureflag.FeatureFlagDataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetEntitlementImplTest {

    private class SutFixture(subscriptionRequired: Boolean = true) {
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val userId = Uuid.random()
        val tier = SubscriptionTier.stub()
        val subscriptionDataSource = mockk<SubscriptionDataSource>()
        val featureFlagDataSource = mockk<FeatureFlagDataSource> {
            coEvery { isEnabled(BillingFeatureFlag.SUBSCRIPTION_REQUIRED) } returns subscriptionRequired
        }
        val transactionManager = mockk<TransactionManager>()
        val clock = mockk<Clock> { every { now() } returns now }
        val sut = GetEntitlementImpl(
            subscriptionDataSource,
            Entitlements(SubscriptionTiers(listOf(tier))),
            featureFlagDataSource,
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
        assertEquals(Entitlement(fixture.tier.benefits, fixture.now + 6.days), result.getOrThrow())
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
    fun `should give everyone everything while no subscription is required`() = runUnitTest {
        given()
        val fixture = SutFixture(subscriptionRequired = false)
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        val everything = Benefits(listOf("online_booking"), maxBusinesses = null, maxEmployees = null)
        assertEquals(Entitlement(everything, until = null), result.getOrThrow())
        coVerify(exactly = 0) { fixture.subscriptionDataSource.getAll(any()) }
    }
}
