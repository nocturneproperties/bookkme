package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.datasource.AppointmentReminderDataSource
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.TestClock
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days

internal class DeleteSentRemindersImplTest {

    private class SutFixture {
        val reminderDataSource = mockk<AppointmentReminderDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val clock = TestClock()
        val sut = DeleteSentRemindersImpl(reminderDataSource, transactionManager, clock)

        init {
            transactionManager.mockTransaction()
        }
    }

    @Test
    fun `should forget reminders of appointments that started more than a day ago`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.reminderDataSource.deleteSentBefore(fixture.clock.now - 1.days) } returns Unit

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.reminderDataSource.deleteSentBefore(fixture.clock.now - 1.days) }
    }

    @Test
    fun `should delete in a read committed transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.reminderDataSource.deleteSentBefore(any()) } returns Unit

        whenn()
        fixture.sut()

        then()
        coVerify(exactly = 1) {
            fixture.transactionManager.transaction<Any>(TransactionIsolation.READ_COMMITTED, any())
        }
    }

    @Test
    fun `should fail when the reminders can't be deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = IllegalStateException("database down")
        coEvery { fixture.reminderDataSource.deleteSentBefore(any()) } throws error

        whenn()
        val result = fixture.sut()

        then()
        assertSame(error, result.exceptionOrNull())
    }
}
