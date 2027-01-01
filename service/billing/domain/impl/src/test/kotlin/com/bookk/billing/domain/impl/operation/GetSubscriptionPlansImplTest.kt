package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SubscriptionPlans
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class GetSubscriptionPlansImplTest {

    @Test
    fun `should return the tiers from the smallest to the largest`() = runUnitTest {
        given()
        val small = SubscriptionTier.stub(id = "small", order = 1)
        val large = SubscriptionTier.stub(id = "large", order = 2)
        val sut = GetSubscriptionPlansImpl(SubscriptionTiers(listOf(large, small)))

        whenn()
        val result = sut()

        then()
        assertEquals(SubscriptionPlans(listOf(small, large)), result.getOrThrow())
    }
}
