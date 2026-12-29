package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.entity.Device
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import com.bookk.notifications.domain.datasource.DeviceDataSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class CreateDeviceEntryImplTest {

    private class SutFixture {
        val deviceDataSource = mockk<DeviceDataSource>()
        val deletedDeviceDataSource = mockk<DeletedDeviceDataSource>()
        val sut = CreateDeviceEntryImpl(deviceDataSource, deletedDeviceDataSource, mockedTransactionManager())
        val deviceUuid = Uuid.random()
        val authId = Uuid.random()
        val userId = Uuid.random()
        val createdAt = Instant.fromEpochSeconds(10)

        suspend fun create(): Result<Unit> {
            return sut(deviceUuid, authId, userId, Language.UK, createdAt)
        }
    }

    @Test
    fun `should create a device entry dated by its event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            coEvery { deletedDeviceDataSource.isDeletedSinceForShare(authId, deviceUuid, createdAt) } returns false
            coEvery { deviceDataSource.getOrCreate(authId, deviceUuid, userId, Language.UK, createdAt) } returns
                Device.stub(authId = authId, deviceId = deviceUuid, userId = userId, language = Language.UK)
        }

        whenn()
        val result = fixture.create()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            with(fixture) { deviceDataSource.getOrCreate(authId, deviceUuid, userId, Language.UK, createdAt) }
        }
    }

    @Test
    fun `should not bring back a device deleted after it was created`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            coEvery { deletedDeviceDataSource.isDeletedSinceForShare(authId, deviceUuid, createdAt) } returns true
            coEvery { deviceDataSource.getOrCreate(any(), any(), any(), any(), any()) } returns Device.stub()
        }

        whenn()
        val result = fixture.create()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.deviceDataSource.getOrCreate(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `should return failure when datasource throws`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            coEvery { deletedDeviceDataSource.isDeletedSinceForShare(any(), any(), any()) } returns false
            coEvery { deviceDataSource.getOrCreate(any(), any(), any(), any(), any()) } throws
                RuntimeException("db error")
        }

        whenn()
        val result = fixture.create()

        then()
        assertTrue(result.isFailure)
    }
}
