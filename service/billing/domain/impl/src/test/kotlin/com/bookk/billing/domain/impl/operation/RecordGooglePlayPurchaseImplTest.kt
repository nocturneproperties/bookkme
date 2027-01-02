package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class RecordGooglePlayPurchaseImplTest {

    private class SutFixture {
        val userId = Uuid.random()
        val overview = SubscriptionOverview.stub()
        val recordPurchase = mockk<RecordPurchase> {
            coEvery { this@mockk.invoke(any(), any(), any(), any()) } returns Result.success(Unit)
        }
        val getSubscription = mockk<GetSubscription> {
            coEvery { this@mockk.invoke(userId, isDemo = false) } returns Result.success(overview)
        }
        val sut = RecordGooglePlayPurchaseImpl(recordPurchase, getSubscription)
    }

    @Test
    fun `should record the purchase and answer what the owner has now, every time it is sent`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val results = List(2) { fixture.sut(fixture.userId, isDemo = false, "purchase-token") }

        then()
        assertEquals(List(2) { fixture.overview }, results.map { it.getOrThrow() })
        coVerify(exactly = 2) {
            fixture.recordPurchase(
                fixture.userId,
                isDemo = false,
                SubscriptionSource.GOOGLE_PLAY,
                SourceSubscriptionId("purchase-token"),
            )
        }
    }

    @Test
    fun `should pass on why a purchase could not be recorded`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val refusal = RecordPurchase.Error.PurchasePending()
        coEvery { fixture.recordPurchase(any(), any(), any(), any()) } returns Result.failure(refusal)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, "purchase-token")

        then()
        assertEquals(refusal, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.getSubscription(any(), any()) }
    }
}
