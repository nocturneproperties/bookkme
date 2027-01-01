package com.bookk.billing.domain.api.entity

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Instant

internal class SubscriptionTest {

    private val periodEnd = Instant.parse("2027-02-01T10:00:00Z")

    @Test
    fun `should keep a cancelled subscription two days longer so the store is asked before access ends`() = runUnitTest {
        given()
        val subscription = Subscription.stub(renews = false, periodEndsAt = periodEnd)

        whenn()
        val statuses = subscription.statusesAround(periodEnd + 2.days)

        then()
        assertEquals(listOf(SubscriptionStatus.ACTIVE, SubscriptionStatus.EXPIRED), statuses)
    }

    @Test
    fun `should keep a renewing subscription for the store's grace period while the store sends no news`() =
        runUnitTest {
            given()
            val subscription = Subscription.stub(renews = true, periodEndsAt = periodEnd)

            whenn()
            val statuses = subscription.statusesAround(periodEnd + 16.days)

            then()
            assertEquals(listOf(SubscriptionStatus.ACTIVE, SubscriptionStatus.EXPIRED), statuses)
        }

    @Test
    fun `should keep a subscription in grace two days longer than the store's grace period`() = runUnitTest {
        given()
        val graceEnd = periodEnd + 6.days
        val subscriptions = listOf(true, false).map {
            Subscription.stub(
                status = SubscriptionStatus.GRACE,
                renews = it,
                periodEndsAt = periodEnd,
                graceEndsAt = graceEnd,
            )
        }

        whenn()
        val statuses = subscriptions.map { it.statusesAround(graceEnd + 2.days) }

        then()
        val expected = listOf(SubscriptionStatus.GRACE, SubscriptionStatus.EXPIRED)
        assertEquals(listOf(expected, expected), statuses)
    }

    @Test
    fun `should give a grace period without an end the length set in the stores`() = runUnitTest {
        given()
        val subscription = Subscription.stub(
            status = SubscriptionStatus.GRACE,
            periodEndsAt = periodEnd,
            graceEndsAt = null,
        )

        whenn()
        val accessEnd = subscription.accessEndsAt()

        then()
        assertEquals(periodEnd + 18.days, accessEnd)
    }

    @Test
    fun `should ignore an old grace period once the subscription is active again`() = runUnitTest {
        given()
        val subscriptions = listOf(true, false).map {
            Subscription.stub(renews = it, periodEndsAt = periodEnd, graceEndsAt = periodEnd - 20.days)
        }

        whenn()
        val accessEnds = subscriptions.map { it.accessEndsAt() }

        then()
        assertEquals(listOf(periodEnd + 16.days, periodEnd + 2.days), accessEnds)
    }

    @Test
    fun `should keep a refunded subscription expired before its period ends`() = runUnitTest {
        given()
        val subscription = Subscription.stub(status = SubscriptionStatus.EXPIRED, periodEndsAt = periodEnd)

        whenn()
        val status = subscription.asOf(periodEnd - 20.days).status

        then()
        assertEquals(SubscriptionStatus.EXPIRED, status)
    }

    @Test
    fun `should say when a subscription ended`() = runUnitTest {
        given()
        val refundedAt = periodEnd - 20.days
        val refunded = Subscription.stub(
            status = SubscriptionStatus.EXPIRED,
            periodEndsAt = periodEnd,
            endedAt = refundedAt,
        )
        val cancelled = Subscription.stub(renews = false, periodEndsAt = periodEnd)
        val active = Subscription.stub(renews = true, periodEndsAt = periodEnd)

        whenn()
        val endedAt = listOf(refunded, cancelled, active).map { it.asOf(periodEnd + 2.days).endedAt }

        then()
        assertEquals(listOf(refundedAt, periodEnd + 2.days, null), endedAt)
    }

    private fun Subscription.statusesAround(end: Instant): List<SubscriptionStatus> {
        return listOf(end - 1.microseconds, end).map { asOf(it).status }
    }
}
