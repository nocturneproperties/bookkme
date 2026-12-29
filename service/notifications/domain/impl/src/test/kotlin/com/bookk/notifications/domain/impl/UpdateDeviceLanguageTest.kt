package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.datasource.DeletedDeviceDataSource
import com.bookk.notifications.domain.datasource.DeviceDataSource
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateDeviceLanguageTest {

    private class SutFixture {
        val deviceDataSource = mockk<DeviceDataSource>()
        val deletedDeviceDataSource = mockk<DeletedDeviceDataSource>()
        val transactionManager = mockedTransactionManager()
        val sut = UpdateDeviceLanguage(deviceDataSource, deletedDeviceDataSource, transactionManager)
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val updatedAt = Instant.fromEpochSeconds(10)

        fun deviceIsDeleted(deleted: Boolean) {
            coEvery { deletedDeviceDataSource.isDeletedSinceForShare(authId, deviceUuid, updatedAt) } returns deleted
        }

        suspend fun update(): Result<Unit> {
            return sut(authId, deviceUuid, Language.UK, updatedAt)
        }
    }

    @Test
    fun `should update the language inside a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        var updatedInTransaction = false
        with(fixture) {
            deviceIsDeleted(false)
            coEvery { deviceDataSource.updateLanguage(authId, deviceUuid, Language.UK, updatedAt) } coAnswers {
                updatedInTransaction = transactionManager.isInTransaction()
            }
        }

        whenn()
        val result = fixture.update()

        then()
        assertTrue(result.isSuccess)
        assertTrue(updatedInTransaction)
    }

    @Test
    fun `should skip a language change older than the device's deletion`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.deviceIsDeleted(true)
        coEvery { fixture.deviceDataSource.updateLanguage(any(), any(), any(), any()) } just Runs

        whenn()
        val result = fixture.update()

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.deviceDataSource.updateLanguage(any(), any(), any(), any()) }
    }

    @Test
    fun `should fail for a device that isn't stored yet so the event is retried`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.deviceIsDeleted(false)
        coEvery { fixture.deviceDataSource.updateLanguage(any(), any(), any(), any()) } throws Error.NotFound()

        whenn()
        val result = fixture.update()

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }
}
