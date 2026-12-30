package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.billing.client.api.export.BillingUserDataExport
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ExportUserBillingDataImplTest {

    private class SutFixture {
        val userId = Uuid.random()
        val subscriptionDataSource = mockk<SubscriptionDataSource>()
        val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = ExportUserBillingDataImpl(subscriptionDataSource, subscriptionOwnerDataSource, transactionManager)

        init {
            transactionManager.mockTransaction()
        }
    }

    @Test
    fun `should export every subscription as it is stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val purchaseAccountId = Uuid.random()
        val periodEnd = Instant.parse("2027-02-01T10:00:00Z")
        val graceEnd = Instant.parse("2027-02-07T10:00:00Z")
        val end = Instant.parse("2027-01-20T10:00:00Z")
        val grace = Subscription.stub(
            source = SubscriptionSource.GOOGLE_PLAY,
            tierId = "plus",
            period = SubscriptionPeriod.YEARLY,
            status = SubscriptionStatus.GRACE,
            trial = true,
            renews = true,
            periodEndsAt = periodEnd,
            graceEndsAt = graceEnd,
        )
        val ended = Subscription.stub(
            tierId = "solo",
            status = SubscriptionStatus.EXPIRED,
            renews = false,
            periodEndsAt = periodEnd,
            endedAt = end,
        )
        coEvery { fixture.subscriptionOwnerDataSource.findPurchaseAccountId(fixture.userId) } returns purchaseAccountId
        coEvery { fixture.subscriptionDataSource.getAll(fixture.userId) } returns listOf(grace, ended)

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        val expected = BillingUserDataExport(
            purchaseAccountId = purchaseAccountId,
            subscriptions = listOf(
                BillingUserDataExport.SubscriptionExport(
                    store = "GOOGLE_PLAY",
                    tier = "plus",
                    period = "YEARLY",
                    status = "GRACE",
                    trial = true,
                    renews = true,
                    periodEndsAt = periodEnd,
                    graceEndsAt = graceEnd,
                    endedAt = null,
                ),
                BillingUserDataExport.SubscriptionExport(
                    store = "APP_STORE",
                    tier = "solo",
                    period = "MONTHLY",
                    status = "EXPIRED",
                    trial = false,
                    renews = false,
                    periodEndsAt = periodEnd,
                    graceEndsAt = null,
                    endedAt = end,
                ),
            ),
        )
        assertEquals(expected, result.getOrNull())
    }

    @Test
    fun `should export nothing for a user billing never saw`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.subscriptionOwnerDataSource.findPurchaseAccountId(fixture.userId) } returns null
        coEvery { fixture.subscriptionDataSource.getAll(fixture.userId) } returns emptyList()

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        assertEquals(BillingUserDataExport(purchaseAccountId = null, subscriptions = emptyList()), result.getOrNull())
    }

    @Test
    fun `should fail when the subscriptions can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = IllegalStateException("database down")
        coEvery { fixture.subscriptionOwnerDataSource.findPurchaseAccountId(fixture.userId) } throws error

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        assertSame(error, result.exceptionOrNull())
    }
}
