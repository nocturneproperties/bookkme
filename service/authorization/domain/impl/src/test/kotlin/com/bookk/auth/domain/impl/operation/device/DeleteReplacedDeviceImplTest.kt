package com.bookk.auth.domain.impl.operation.device

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.identification.entity.Device
import com.bookk.auth.domain.api.identification.entity.DeviceInfo
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AuthEvent
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DeleteReplacedDeviceImplTest {

    private class SutFixture {
        val deviceDataSource = mockk<DeviceDataSource>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val transactionManager = mockk<TransactionManager>()
        val sut = DeleteReplacedDeviceImpl(deviceDataSource, eventProducer, transactionManager)
        val replacedAt: Instant = Instant.fromEpochSeconds(1_000_000)

        fun stubDevice(lastLogInAt: Instant?): Device {
            val device = Device.stub(
                authRecord = Authentication.stub(),
                deviceInfo = DeviceInfo.stub(lastLogInAt = lastLogInAt),
            )
            transactionManager.mockTransaction()
            val authId = device.authRecord.id
            coEvery { deviceDataSource.getDeviceByAuthIdAndUUIDForUpdate(authId, device.deviceInfo.deviceUUID) } returns
                device
            coJustRun { deviceDataSource.deleteDevice(device.deviceInfo.id) }
            return device
        }
    }

    @Test
    fun `should delete a device replaced on the same app installation`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = fixture.stubDevice(lastLogInAt = fixture.replacedAt - 10.minutes)

        whenn()
        val result = fixture.sut.invoke(device.authRecord.id, device.deviceInfo.deviceUUID, fixture.replacedAt)

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.deviceDataSource.getDeviceByAuthIdAndUUIDForUpdate(
                device.authRecord.id,
                device.deviceInfo.deviceUUID,
            )
            fixture.deviceDataSource.deleteDevice(device.deviceInfo.id)
        }
    }

    @Test
    fun `should announce the deleted device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = fixture.stubDevice(lastLogInAt = null)

        whenn()
        fixture.sut.invoke(device.authRecord.id, device.deviceInfo.deviceUUID, fixture.replacedAt)

        then()
        val expected = AuthEvent.DeviceDeleted(device.deviceInfo.deviceUUID, authId = device.authRecord.id)
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<AuthEvent.DeviceDeleted> { it.deviceUuid == expected.deviceUuid && it.authId == expected.authId },
                any(),
            )
        }
    }

    @Test
    fun `should keep a device that signed in after it was replaced`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = fixture.stubDevice(lastLogInAt = fixture.replacedAt + 1.minutes)

        whenn()
        val result = fixture.sut.invoke(device.authRecord.id, device.deviceInfo.deviceUUID, fixture.replacedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.deviceDataSource.deleteDevice(any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any<AuthEvent.DeviceDeleted>(), any()) }
    }

    @Test
    fun `should do nothing for a device that is already gone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        fixture.transactionManager.mockTransaction()
        coEvery { fixture.deviceDataSource.getDeviceByAuthIdAndUUIDForUpdate(authId, deviceUuid) } returns null

        whenn()
        val result = fixture.sut.invoke(authId, deviceUuid, fixture.replacedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.deviceDataSource.deleteDevice(any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any<AuthEvent.DeviceDeleted>(), any()) }
    }
}
