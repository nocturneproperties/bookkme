package com.bookk.notifications.domain.impl

import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.client.NotificationsEvent
import com.bookk.notifications.domain.api.entity.Device
import com.bookk.notifications.domain.datasource.DeviceDataSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class UpdatePushNotificationTokenImplTest {

    private class SutFixture {
        val deviceDataSource = mockk<DeviceDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val sut = UpdatePushNotificationTokenImpl(deviceDataSource, eventProducer, transactionManager)

        fun stubTokenUpdate(device: Device, replaced: List<Uuid> = emptyList()) {
            transactionManager.mockTransaction()
            val token = requireNotNull(device.notificationToken)
            coEvery { deviceDataSource.updateToken(device.authId, device.deviceUuid, token) } returns device
            coEvery { deviceDataSource.getOlderDevicesWithSameToken(device.authId, device.deviceUuid) } returns
                replaced
        }
    }

    @Test
    fun `should update push notification token and return updated device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceId = Uuid.random()
        val authId = Uuid.random()
        val token = "fcm-token-abc123"
        val updatedDevice = Device.stub(authId = authId, deviceId = deviceId, notificationToken = token)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.updateToken(authId, deviceId, token) } returns updatedDevice
            coEvery { deviceDataSource.getOlderDevicesWithSameToken(authId, deviceId) } returns emptyList()
        }

        whenn()
        val result = fixture.sut.invoke(authId, deviceId, token)

        then()
        assertTrue(result.isSuccess)
        assertEquals(updatedDevice, result.getOrNull())
        coVerify(exactly = 1) { fixture.deviceDataSource.updateToken(authId, deviceId, token) }
    }

    @Test
    fun `should return failure when datasource throws`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceId = Uuid.random()
        val authId = Uuid.random()
        val token = "fcm-token-abc123"
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { deviceDataSource.updateToken(authId, deviceId, token) } throws
                RuntimeException("device not found")
        }

        whenn()
        val result = fixture.sut.invoke(authId, deviceId, token)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should look up the account's older devices holding the same token after storing it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = Device.stub(notificationToken = "fcm-token")
        fixture.stubTokenUpdate(device, replaced = listOf(Uuid.random()))

        whenn()
        fixture.sut.invoke(device.authId, device.deviceUuid, "fcm-token")

        then()
        coVerifyOrder {
            fixture.deviceDataSource.updateToken(device.authId, device.deviceUuid, "fcm-token")
            fixture.deviceDataSource.getOlderDevicesWithSameToken(device.authId, device.deviceUuid)
        }
    }

    @Test
    fun `should announce every replaced device so the auth service deletes it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = Device.stub(notificationToken = "fcm-token")
        val replaced = listOf(Uuid.random(), Uuid.random())
        fixture.stubTokenUpdate(device, replaced)
        val events = mutableListOf<NotificationsEvent.DeviceReplaced>()
        coEvery { fixture.eventProducer.send(capture(events), any()) } returns Unit

        whenn()
        fixture.sut.invoke(device.authId, device.deviceUuid, "fcm-token")

        then()
        assertEquals(replaced, events.map { it.deviceUuid })
        assertTrue(events.all { it.authId == device.authId && it.replacedBy == device.deviceUuid })
    }

    @Test
    fun `should announce nothing when no other device holds the token`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val device = Device.stub(notificationToken = "fcm-token")
        fixture.stubTokenUpdate(device)

        whenn()
        val result = fixture.sut.invoke(device.authId, device.deviceUuid, "fcm-token")

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.eventProducer.send(any<NotificationsEvent.DeviceReplaced>(), any()) }
    }
}
