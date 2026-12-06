package com.bookk.notifications.domain.impl.notification

import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.entity.BusinessNotifications
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.api.entity.NotificationChannelSettings
import com.bookk.notifications.domain.api.entity.NotificationSettings
import com.bookk.notifications.domain.api.entity.PersonalNotifications
import com.bookk.notifications.domain.datasource.NotificationSettingsDataSource
import com.bookk.notifications.domain.impl.channel.DataPushSender
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class SendDataPushTest {

    private class SutFixture {
        val notificationDataSource = mockk<NotificationSettingsDataSource>()
        val dataPushSender = mockk<DataPushSender>()
        val transactionManager = mockedTransactionManager()
        val sut = SendDataPush(notificationDataSource, dataPushSender, transactionManager)
    }

    private fun dataPush(): DataPush {
        return DataPush(type = NotificationType.BUSINESS_APPOINTMENT, data = mapOf("type" to "resolved"))
    }

    private fun pushOn(userId: Uuid): NotificationSettings {
        return NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = true),
            ),
        )
    }

    @Test
    fun `should send a data push when push notifications are on for its type`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val push = dataPush()
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns pushOn(userId)
            coEvery { dataPushSender.sendData(userId, push) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, push)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.dataPushSender.sendData(userId, push) }
    }

    @Test
    fun `should drop the data push when the user has no settings because the account was deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        coEvery { fixture.notificationDataSource.getByUserId(userId) } returns null

        whenn()
        val result = fixture.sut.invoke(userId, dataPush())

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.dataPushSender.sendData(any(), any()) }
    }

    @Test
    fun `should not send a data push when its notification type is off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val settings = NotificationSettings.stub(
            userId = userId,
            personal = PersonalNotifications.stub(appointments = false, reminders = false),
            business = BusinessNotifications.stub(appointments = false, reminders = false, schedule = false),
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = true),
            ),
        )
        coEvery { fixture.notificationDataSource.getByUserId(userId) } returns settings

        whenn()
        val result = fixture.sut.invoke(userId, dataPush())

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.dataPushSender.sendData(any(), any()) }
    }

    @Test
    fun `should not send a data push when the push channel is off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = false),
            ),
        )
        coEvery { fixture.notificationDataSource.getByUserId(userId) } returns settings

        whenn()
        val result = fixture.sut.invoke(userId, dataPush())

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.dataPushSender.sendData(any(), any()) }
    }

    @Test
    fun `should read notification settings inside a transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        var readInTransaction = false
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } coAnswers {
                readInTransaction = transactionManager.isInTransaction()
                NotificationSettings.stub(userId = userId, channels = emptyList())
            }
        }

        whenn()
        fixture.sut.invoke(userId, dataPush())

        then()
        assertTrue(readInTransaction)
    }

    @Test
    fun `should send a data push outside the settings read transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val push = dataPush()
        var sentInTransaction = true
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns pushOn(userId)
            coEvery { dataPushSender.sendData(userId, push) } coAnswers {
                sentInTransaction = transactionManager.isInTransaction()
                Result.success(Unit)
            }
        }

        whenn()
        fixture.sut.invoke(userId, push)

        then()
        assertFalse(sentInTransaction)
    }

    @Test
    fun `should fail when the data push sender fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val push = dataPush()
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns pushOn(userId)
            coEvery { dataPushSender.sendData(userId, push) } returns Result.failure(IllegalStateException("down"))
        }

        whenn()
        val result = fixture.sut.invoke(userId, push)

        then()
        assertTrue(result.exceptionOrNull() is IllegalStateException)
    }
}
