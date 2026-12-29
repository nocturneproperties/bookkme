package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import com.bookk.notifications.domain.datasource.DeviceDataSource
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.just
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeleteDeviceByUUIDImplTest {

    private class SutFixture {
        val deviceDataSource = mockk<DeviceDataSource>()
        val deletedDeviceDataSource = mockk<DeletedDeviceDataSource>()
        val sut = DeleteDeviceByUUIDImpl(deviceDataSource, deletedDeviceDataSource, mockedTransactionManager())
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val deletedAt = Instant.fromEpochSeconds(10)
    }

    @Test
    fun `should remember the deletion before deleting the device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            coEvery { deletedDeviceDataSource.markDeleted(authId, deviceUuid, deletedAt) } just Runs
            coEvery { deviceDataSource.deleteUpdatedBy(authId, deviceUuid, deletedAt) } just Runs
        }

        whenn()
        val result = with(fixture) { sut(authId, deviceUuid, deletedAt) }

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            with(fixture) {
                deletedDeviceDataSource.markDeleted(authId, deviceUuid, deletedAt)
                deviceDataSource.deleteUpdatedBy(authId, deviceUuid, deletedAt)
            }
        }
    }

    @Test
    fun `should return failure when datasource throws`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            coEvery { deletedDeviceDataSource.markDeleted(any(), any(), any()) } just Runs
            coEvery { deviceDataSource.deleteUpdatedBy(any(), any(), any()) } throws RuntimeException("db error")
        }

        whenn()
        val result = with(fixture) { sut(authId, deviceUuid, deletedAt) }

        then()
        assertTrue(result.isFailure)
    }
}
