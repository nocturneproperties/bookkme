package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SubscriptionPlans
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.impl.BillingSettings
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class GetSubscriptionPlansImplTest {

    private class SutFixture(
        connectedSources: Set<SubscriptionSource> = SubscriptionSource.entries.toSet(),
        tiers: List<SubscriptionTier> = listOf(SubscriptionTier.stub()),
    ) {
        val sut = GetSubscriptionPlansImpl(SubscriptionTiers(tiers), BillingSettings(connectedSources))
    }

    @Test
    fun `should return the tiers from the smallest to the largest`() = runUnitTest {
        given()
        val small = SubscriptionTier.stub(id = "small", order = 1)
        val large = SubscriptionTier.stub(id = "large", order = 2)
        val fixture = SutFixture(tiers = listOf(large, small))

        whenn()
        val result = fixture.sut()

        then()
        assertEquals(listOf(small, large), result.getOrThrow().tiers)
    }

    @Test
    fun `should say that a subscription is needed once one store is connected`() = runUnitTest {
        given()
        val fixtures = SubscriptionSource.entries.map { SutFixture(connectedSources = setOf(it)) }

        whenn()
        val results = fixtures.map { it.sut() }

        then()
        assertEquals(listOf(true, true), results.map { it.getOrThrow().subscriptionNeeded })
    }

    @Test
    fun `should say that no subscription is needed when no store is connected`() = runUnitTest {
        given()
        val tier = SubscriptionTier.stub()
        val fixture = SutFixture(connectedSources = emptySet(), tiers = listOf(tier))

        whenn()
        val result = fixture.sut()

        then()
        assertEquals(SubscriptionPlans(subscriptionNeeded = false, tiers = listOf(tier)), result.getOrThrow())
    }
}
