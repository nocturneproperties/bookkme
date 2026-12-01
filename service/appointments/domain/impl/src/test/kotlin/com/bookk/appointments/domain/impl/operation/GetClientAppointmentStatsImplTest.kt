package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class GetClientAppointmentStatsImplTest {

    private class SutFixture {
        val statsDataSource = mockk<ClientAppointmentStatsDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetClientAppointmentStatsImpl(statsDataSource, appointmentPermissionDataSource, transactionManager)
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val clientId = Uuid.random()

        fun grant(permission: ResourcePermission) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } returns permission
        }
    }

    @Test
    fun `should return the stored counts of the client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stats = ClientAppointmentStats.stub(clientId = fixture.clientId, appointmentCount = 7, noShowCount = 2)
        with(fixture) {
            grant(ResourcePermission(view = true, update = false, delete = false))
            coEvery { statsDataSource.get(businessId, clientId) } returns stats
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, fixture.clientId)

        then()
        assertEquals(stats, result.getOrThrow())
        coVerifyOrder {
            fixture.appointmentPermissionDataSource.getPermission(fixture.userId, fixture.businessId)
            fixture.statsDataSource.get(fixture.businessId, fixture.clientId)
        }
    }

    @Test
    fun `should return zero counts for a client without appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            grant(ResourcePermission(view = true, update = false, delete = false))
            coEvery { statsDataSource.get(businessId, clientId) } returns ClientAppointmentStats.none(clientId)
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, fixture.clientId)

        then()
        assertEquals(
            ClientAppointmentStats(fixture.clientId, appointmentCount = 0, noShowCount = 0),
            result.getOrThrow(),
        )
    }

    @Test
    fun `should return failure when the caller can't view the business appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.grant(ResourcePermission.NONE)

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, fixture.clientId)

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.statsDataSource.get(any(), any()) }
    }

    @Test
    fun `should return failure when the caller is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { appointmentPermissionDataSource.getPermission(userId, businessId) } throws
                EmployeeAccessSuspended()
        }

        whenn()
        val result = fixture.sut(fixture.userId, fixture.businessId, fixture.clientId)

        then()
        assertTrue(result.exceptionOrNull() is EmployeeAccessSuspended)
        coVerify(exactly = 0) { fixture.statsDataSource.get(any(), any()) }
    }
}
