package com.bookk.notifications.domain.impl

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.entity.Device
import com.bookk.notifications.domain.datasource.DeviceDataSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class DeletePushNotificationTokenImplTest {

    private class SutFixture {
        val deviceDataSource = mockk<DeviceDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = DeletePushNotificationTokenImpl(deviceDataSource, transactionManager)
    }

    @Test
    fun `should remove the push notification token of the caller's device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        val device = Device.stub(authId = authId, deviceId = deviceUuid, notificationToken = null)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.updateToken(authId, deviceUuid, null) } returns device
        }

        whenn()
        val result = fixture.sut.invoke(authId, deviceUuid)

        then()
        assertTrue(result.isSuccess)
        assertEquals(Unit, result.getOrNull())
        coVerify(exactly = 1) { fixture.deviceDataSource.updateToken(authId, deviceUuid, null) }
    }

    @Test
    fun `should return not found when the caller has no such device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.updateToken(authId, deviceUuid, null) } throws Error.NotFound()
        }

        whenn()
        val result = fixture.sut.invoke(authId, deviceUuid)

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }
}
