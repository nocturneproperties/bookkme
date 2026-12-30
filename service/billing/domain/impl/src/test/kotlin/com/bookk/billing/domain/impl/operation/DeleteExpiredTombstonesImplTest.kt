package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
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
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

internal class DeleteExpiredTombstonesImplTest {

    private class SutFixture {
        val now = Instant.parse("2027-03-15T10:00:00Z")
        val deletedUserDataSource = mockk<DeletedUserDataSource>(relaxUnitFun = true)
        val transactionManager = mockk<TransactionManager>()
        val clock = mockk<Clock> { every { now() } returns now }
        val sut = DeleteExpiredTombstonesImpl(deletedUserDataSource, transactionManager, clock)

        init {
            transactionManager.mockTransaction()
        }
    }

    @Test
    fun `should forget users deleted more than 60 days ago in a read committed transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any())
            fixture.deletedUserDataSource.deleteMarkedBefore(fixture.now - 60.days)
        }
    }

    @Test
    fun `should fail when the tombstones can't be deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = IllegalStateException("database down")
        coEvery { fixture.deletedUserDataSource.deleteMarkedBefore(any()) } throws error

        whenn()
        val result = fixture.sut()

        then()
        assertSame(error, result.exceptionOrNull())
    }
}
