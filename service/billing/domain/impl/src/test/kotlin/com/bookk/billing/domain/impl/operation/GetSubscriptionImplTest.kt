package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.BillingFeatureFlag
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetSubscriptionImplTest {

    private class SutFixture(subscriptionRequired: Boolean = true) {
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val userId = Uuid.random()
        val purchaseAccountId = Uuid.random()
        val small = SubscriptionTier.stub(id = "small", order = 1)
        val large = SubscriptionTier.stub(id = "large", order = 2)
        val subscriptionDataSource = mockk<SubscriptionDataSource>()
        val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource> {
            coEvery { getOrCreatePurchaseAccountId(userId) } returns purchaseAccountId
        }
        val deletedUserDataSource = mockk<DeletedUserDataSource> {
            coEvery { isDeletedForShare(userId) } returns false
        }
        val featureFlagDataSource = mockk<FeatureFlagDataSource> {
            coEvery { isEnabled(BillingFeatureFlag.SUBSCRIPTION_REQUIRED) } returns subscriptionRequired
        }
        val transactionManager = mockk<TransactionManager>()
        val clock = mockk<Clock> { every { now() } returns now }
        val sut = GetSubscriptionImpl(
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            deletedUserDataSource,
            Entitlements(SubscriptionTiers(listOf(small, large))),
            featureFlagDataSource,
            transactionManager,
            clock,
        )

        fun subscribe(vararg subscriptions: Subscription) {
            coEvery { subscriptionDataSource.getAll(userId) } returns subscriptions.toList()
            transactionManager.mockTransaction()
        }
    }

    @Test
    fun `should return the subscription with what it gives and the id to buy with`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subscription = Subscription.stub(
            tierId = "small",
            renews = false,
            periodEndsAt = fixture.now + 4.days,
        )
        fixture.subscribe(subscription)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false)

        then()
        val expected = SubscriptionOverview(
            entitlement = Entitlement(fixture.small.benefits, fixture.now + 6.days),
            subscriptions = listOf(subscription),
            purchaseAccountId = fixture.purchaseAccountId,
        )
        assertEquals(expected, result.getOrThrow())
    }

    @Test
    fun `should return both active subscriptions with the one that counts first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val small = Subscription.stub(tierId = "small", periodEndsAt = fixture.now + 300.days)
        val large = Subscription.stub(tierId = "large", periodEndsAt = fixture.now + 3.days)
        val ended = Subscription.stub(status = SubscriptionStatus.EXPIRED, tierId = "large")
        fixture.subscribe(small, ended, large)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false)

        then()
        assertEquals(listOf(large, small), result.getOrThrow().subscriptions)
    }

    @Test
    fun `should return only the last ended subscription as expired when none is active`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val older = Subscription.stub(status = SubscriptionStatus.EXPIRED, periodEndsAt = fixture.now - 90.days)
        val latest = Subscription.stub(tierId = "small", renews = false, periodEndsAt = fixture.now - 3.days)
        fixture.subscribe(older, latest)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false)

        then()
        val overview = result.getOrThrow()
        assertEquals(Entitlement.NONE, overview.entitlement)
        val ended = latest.copy(status = SubscriptionStatus.EXPIRED, endedAt = fixture.now - 1.days)
        assertEquals(listOf(ended), overview.subscriptions)
    }

    @Test
    fun `should return the one that ended last and not a refunded one with a later period end`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val refunded = Subscription.stub(
            status = SubscriptionStatus.EXPIRED,
            periodEndsAt = fixture.now + 200.days,
            endedAt = fixture.now - 150.days,
        )
        val lapsed = Subscription.stub(
            status = SubscriptionStatus.EXPIRED,
            periodEndsAt = fixture.now - 30.days,
            endedAt = fixture.now - 30.days,
        )
        fixture.subscribe(refunded, lapsed)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false)

        then()
        assertEquals(listOf(lapsed), result.getOrThrow().subscriptions)
    }

    @Test
    fun `should return no subscription to a user who never bought one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribe()

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false)

        then()
        assertEquals(
            SubscriptionOverview(Entitlement.NONE, emptyList(), fixture.purchaseAccountId),
            result.getOrThrow(),
        )
    }

    @Test
    fun `should refuse a demo account without reading the database`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = true)

        then()
        assertTrue(result.exceptionOrNull() is GetSubscription.Error.DemoRestricted)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should still show what was bought while no subscription is required`() = runUnitTest {
        given()
        val fixture = SutFixture(subscriptionRequired = false)
        val subscription = Subscription.stub(tierId = "small", periodEndsAt = fixture.now + 4.days)
        fixture.subscribe(subscription)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false)

        then()
        assertEquals(
            SubscriptionOverview(Entitlement.EVERYTHING, listOf(subscription), fixture.purchaseAccountId),
            result.getOrThrow(),
        )
    }

    @Test
    fun `should create no purchase account for an erased user whose token still works`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.subscribe()
        coEvery { fixture.deletedUserDataSource.isDeletedForShare(fixture.userId) } returns true

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.subscriptionOwnerDataSource.getOrCreatePurchaseAccountId(any()) }
    }
}
