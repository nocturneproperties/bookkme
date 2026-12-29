package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

internal class DeleteExpiredTombstonesImplTest {

    private class SutFixture {
        val deletedDeviceDataSource = mockk<DeletedDeviceDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = DeleteExpiredTombstonesImpl(deletedDeviceDataSource, transactionManager)

        init {
            transactionManager.mockTransaction()
        }
    }

    @Test
    fun `should forget devices deleted more than 60 days ago in a read committed transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val cutoff = slot<Instant>()
        coEvery { fixture.deletedDeviceDataSource.deleteMarkedBefore(capture(cutoff)) } returns Unit
        val startedAt = Clock.System.now()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertTrue(cutoff.captured in (startedAt - 60.days)..(Clock.System.now() - 60.days))
        coVerify(exactly = 1) {
            fixture.transactionManager.transaction<Unit>(TransactionIsolation.READ_COMMITTED, any())
        }
    }

    @Test
    fun `should return the failure of the datasource`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("db error")
        coEvery { fixture.deletedDeviceDataSource.deleteMarkedBefore(any()) } throws error

        whenn()
        val result = fixture.sut()

        then()
        assertSame(error, result.exceptionOrNull())
    }
}
