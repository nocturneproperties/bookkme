package com.bookk.billing.domain.impl.store

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.datasource.StoreReadError
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal class SubscriptionStoresTest {

    private class SutFixture {
        val startedAt = Instant.parse("2027-01-15T10:00:00Z")
        val sourceId = SourceSubscriptionId("purchase-token")
        val store = mockk<SubscriptionStore> { every { source } returns SubscriptionSource.APP_STORE }
        val clock = mockk<Clock> { every { now() } returnsMany listOf(startedAt, startedAt + 9.seconds) }
        val sut = SubscriptionStores(listOf(store), clock)
    }

    @Test
    fun `should date what the store answers with the moment the read started`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val state = StoreSubscription.stub()
        coEvery { fixture.store.read(fixture.sourceId) } returns Result.success(state)

        whenn()
        val reading = fixture.sut.read(SubscriptionSource.APP_STORE, fixture.sourceId)

        then()
        assertEquals(StoreReading.Found(state, fixture.startedAt), reading)
    }

    @Test
    fun `should tell an unknown subscription from a store that can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.store.read(fixture.sourceId) } returnsMany
            listOf(Result.success(null), Result.failure(IllegalStateException("down")))

        whenn()
        val unknown = fixture.sut.read(SubscriptionSource.APP_STORE, fixture.sourceId)
        val failed = fixture.sut.read(SubscriptionSource.APP_STORE, fixture.sourceId)
        val notConnected = fixture.sut.read(SubscriptionSource.GOOGLE_PLAY, fixture.sourceId)

        then()
        assertEquals(
            listOf(StoreReading.Unknown, StoreReading.Unavailable, StoreReading.Unavailable),
            listOf(unknown, failed, notConnected),
        )
    }

    @Test
    fun `should tell a pending purchase and an unknown product from a store that can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.store.read(fixture.sourceId) } returnsMany
            listOf(StoreReadError.PurchasePending(), StoreReadError.ProductUnknown()).map { Result.failure(it) }

        whenn()
        val readings = List(2) { fixture.sut.read(SubscriptionSource.APP_STORE, fixture.sourceId) }

        then()
        assertEquals(listOf(StoreReading.Pending, StoreReading.ProductUnknown), readings)
    }

    @Test
    fun `should log a failed read without the store's message that can hold the token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = IllegalStateException("GET https://store/tokens/purchase-token timed out")
        coEvery { fixture.store.read(fixture.sourceId) } returns Result.failure(error)
        val log = CapturedLog(SubscriptionStores::class.java.name)

        whenn()
        log.use { fixture.sut.read(SubscriptionSource.APP_STORE, fixture.sourceId) }

        then()
        val line = log.linesVisibleInProduction().single()
        assertFalse("purchase-token" in line)
        assertEquals("APP_STORE could not be read: IllegalStateException", line)
    }
}
