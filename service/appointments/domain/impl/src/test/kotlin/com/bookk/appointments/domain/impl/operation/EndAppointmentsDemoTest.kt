package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class EndAppointmentsDemoTest {

    private class SutFixture {
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val transactionManager = mockk<TransactionManager>().apply { mockTransaction() }
        val sut = EndAppointmentsDemo(subscriptionDataSource, transactionManager)
    }

    @Test
    fun `should end the demo of every business the upgraded user owns`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerUserId = Uuid.random()
        coEvery { fixture.subscriptionDataSource.endDemoOfBusinessesOwnedBy(ownerUserId) } returns Unit

        whenn()
        val result = fixture.sut(ownerUserId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.subscriptionDataSource.endDemoOfBusinessesOwnedBy(ownerUserId) }
    }

    @Test
    fun `should fail so the event is retried when the businesses can't be updated`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerUserId = Uuid.random()
        coEvery { fixture.subscriptionDataSource.endDemoOfBusinessesOwnedBy(ownerUserId) } throws
            RuntimeException("db error")

        whenn()
        val result = fixture.sut(ownerUserId)

        then()
        assertTrue(result.isFailure)
    }
}
