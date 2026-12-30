package com.bookk.billing.domain.impl.entitlement

import com.bookk.billing.domain.api.entity.Benefits
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

internal class EntitlementsTest {

    private class SutFixture {
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val small = SubscriptionTier.stub(id = "small", order = 1, benefits = Benefits.stub(maxBusinesses = 1))
        val large = SubscriptionTier.stub(
            id = "large",
            order = 2,
            benefits = Benefits.stub(features = listOf("online_booking", "reports"), maxBusinesses = 5),
        )
        val sut = Entitlements(SubscriptionTiers(listOf(small, large)))
    }

    @Test
    fun `should give an active subscription what its tier gives until its access ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subscription = Subscription.stub(
            tierId = "large",
            renews = false,
            periodEndsAt = fixture.now + 1.days,
        )

        whenn()
        val entitlement = fixture.sut.of(listOf(subscription), fixture.now)

        then()
        val expected = Entitlement(
            subscriptionNeeded = true,
            benefits = fixture.large.benefits,
            until = fixture.now + 1.days,
        )
        assertEquals(expected, entitlement)
    }

    @Test
    fun `should keep the entitlement during the grace period`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subscription = Subscription.stub(
            tierId = "small",
            status = SubscriptionStatus.GRACE,
            periodEndsAt = fixture.now - 1.days,
            graceEndsAt = fixture.now + 2.days,
        )

        whenn()
        val entitlement = fixture.sut.of(listOf(subscription), fixture.now)

        then()
        assertEquals(Entitlement(true, fixture.small.benefits, fixture.now + 2.days), entitlement)
    }

    @Test
    fun `should give nothing without a subscription or once it ended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val expired = Subscription.stub(status = SubscriptionStatus.EXPIRED, periodEndsAt = fixture.now + 9.days)
        val endedNow = Subscription.stub(renews = false, periodEndsAt = fixture.now)

        whenn()
        val entitlements = listOf(emptyList(), listOf(expired), listOf(endedNow)).map {
            fixture.sut.of(it, fixture.now)
        }

        then()
        assertEquals(List(3) { Entitlement.NONE }, entitlements)
    }

    @Test
    fun `should count the larger tier when two stores are active even if it ends first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val small = Subscription.stub(
            source = SubscriptionSource.APP_STORE,
            tierId = "small",
            renews = false,
            periodEndsAt = fixture.now + 300.days,
        )
        val large = Subscription.stub(
            source = SubscriptionSource.GOOGLE_PLAY,
            tierId = "large",
            renews = false,
            periodEndsAt = fixture.now + 3.days,
        )

        whenn()
        val entitlement = fixture.sut.of(listOf(small, large), fixture.now)

        then()
        assertEquals(Entitlement(true, fixture.large.benefits, fixture.now + 3.days), entitlement)
    }

    @Test
    fun `should keep a paying owner entitled when their tier comes from a newer release`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subscription = Subscription.stub(
            tierId = "studio",
            renews = false,
            periodEndsAt = fixture.now + 5.days,
        )

        whenn()
        val entitlement = fixture.sut.of(listOf(subscription), fixture.now)

        then()
        assertEquals(Entitlement(true, fixture.large.benefits, fixture.now + 5.days), entitlement)
    }

    @Test
    fun `should count the one that ends later when two stores have the same tier`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subscriptions = listOf(10, 30, 20).map {
            Subscription.stub(tierId = "small", renews = false, periodEndsAt = fixture.now + it.days)
        }

        whenn()
        val entitlement = fixture.sut.of(subscriptions, fixture.now)

        then()
        assertEquals(fixture.now + 30.days, entitlement.until)
    }
}
