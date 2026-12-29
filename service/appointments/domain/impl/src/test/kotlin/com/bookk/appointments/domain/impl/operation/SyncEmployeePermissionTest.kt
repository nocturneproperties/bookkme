package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.permissions.ResourcePermission
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SyncEmployeePermissionTest {

    private val updatedAt = Instant.fromEpochSeconds(10)

    private class SutFixture {
        val deletedUserDataSource = mockk<DeletedUserDataSource>()
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val appointmentPermissionDataSource = mockk<AppointmentPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = SyncEmployeePermission(
            deletedUserDataSource,
            subscriptionDataSource,
            appointmentPermissionDataSource,
            transactionManager,
        )

        init {
            coEvery { deletedUserDataSource.isDeletedForShare(any()) } returns false
        }
    }

    @Test
    fun `should write the permission when appointments are enabled for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val permission = ResourcePermission(view = true, update = false, delete = false)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.isBusinessEnabled(businessId) } returns true
            coEvery {
                appointmentPermissionDataSource.setPermission(userId, businessId, permission, false, updatedAt)
            } returns
                Unit
        }

        whenn()
        val result = fixture.sut.invoke(userId, businessId, permission, suspended = false, updatedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.appointmentPermissionDataSource.setPermission(userId, businessId, permission, false, updatedAt)
        }
    }

    @Test
    fun `should skip writing the permission when appointments are not enabled for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.isBusinessEnabled(businessId) } returns false
        }

        whenn()
        val result = fixture.sut.invoke(
            userId,
            businessId,
            ResourcePermission(view = false, update = true, delete = false),
            suspended = false,
            updatedAt = updatedAt,
        )

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) {
            fixture.appointmentPermissionDataSource.setPermission(any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `should store the suspension together with the permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.isBusinessEnabled(businessId) } returns true
            coEvery {
                appointmentPermissionDataSource.setPermission(
                    userId,
                    businessId,
                    ResourcePermission.NONE,
                    true,
                    updatedAt,
                )
            } returns
                Unit
        }

        whenn()
        val result = fixture.sut.invoke(userId, businessId, ResourcePermission.NONE, suspended = true, updatedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.appointmentPermissionDataSource.setPermission(
                userId,
                businessId,
                ResourcePermission.NONE,
                true,
                updatedAt,
            )
        }
    }

    @Test
    fun `should not grant anything to a user who is already erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deletedUserDataSource.isDeletedForShare(userId) } returns true
            coEvery { subscriptionDataSource.isBusinessEnabled(businessId) } returns true
            coEvery { appointmentPermissionDataSource.setPermission(any(), any(), any(), any(), any()) } returns Unit
        }

        whenn()
        val result = fixture.sut.invoke(userId, businessId, ResourcePermission.FULL, suspended = false, updatedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) {
            fixture.appointmentPermissionDataSource.setPermission(any(), any(), any(), any(), any())
        }
    }
}
