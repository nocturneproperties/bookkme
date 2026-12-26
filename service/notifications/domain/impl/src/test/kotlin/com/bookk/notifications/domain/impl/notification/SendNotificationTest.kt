package com.bookk.notifications.domain.impl.notification

import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.entity.BusinessNotifications
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.api.entity.Device
import com.bookk.notifications.domain.api.entity.NotificationChannelSettings
import com.bookk.notifications.domain.api.entity.NotificationSettings
import com.bookk.notifications.domain.api.entity.PersonalNotifications
import com.bookk.notifications.domain.datasource.DeviceDataSource
import com.bookk.notifications.domain.datasource.NotificationSettingsDataSource
import com.bookk.notifications.domain.datasource.NotificationTargetDataSource
import com.bookk.notifications.domain.impl.channel.NotificationSender
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import library.email.EmailSendError
import library.email.PlaceholderEmail
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class SendNotificationTest {

    private class SutFixture {
        val notificationDataSource = mockk<NotificationSettingsDataSource>()
        val targetDataSource = mockk<NotificationTargetDataSource>()
        val deviceDataSource = mockk<DeviceDataSource>()
        val emailSender = mockk<NotificationSender>()
        val telegramSender = mockk<NotificationSender>()
        val pushSender = mockk<NotificationSender>()
        val senderMap = mapOf(
            CommunicationChannel.EMAIL to emailSender,
            CommunicationChannel.TELEGRAM to telegramSender,
            CommunicationChannel.PUSH_NOTIFICATIONS to pushSender,
        )
        val transactionManager = mockedTransactionManager()
        val sut = SendNotification(
            notificationDataSource,
            targetDataSource,
            deviceDataSource,
            senderMap,
            transactionManager,
        )
    }

    private fun notificationParams() = NotificationParameters(
        type = NotificationType.PERSONAL_APPOINTMENT,
        push = { PushNotification("Title", "Subtitle", PushSubject("key", emptyMap())) },
        email = { EmailNotification(subject = "Subject", body = "Body") },
        text = { TextNotification(text = "Text") },
    )

    private fun notificationThatNeedsRealEmail() = NotificationParameters(
        type = NotificationType.ACCOUNT,
        push = { PushNotification("Title", "Subtitle", PushSubject("key", emptyMap())) },
        email = { EmailNotification(subject = "Subject", body = "Body") },
        text = { TextNotification(text = "Text") },
        needsRealEmail = true,
    )

    private fun NotificationParameters.copyWithType(type: NotificationType) = NotificationParameters(
        type = type,
        push = push,
        email = email,
        text = text,
    )

    @Test
    fun `should send to all enabled channels`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams()
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = false),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            coEvery { telegramSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 1) { fixture.telegramSender.send(userId, notification) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should not send when all channels are disabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = false),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
        }

        whenn()
        val result = fixture.sut.invoke(userId, notificationParams())

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should not send when notification type is disabled in settings`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val settings = NotificationSettings.stub(
            userId = userId,
            personal = PersonalNotifications.stub(appointments = false, reminders = false),
            business = BusinessNotifications.stub(appointments = false, reminders = false, schedule = false),
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = true),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
        }

        whenn()
        val result = fixture.sut.invoke(userId, notificationParams())

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should send employee notifications even when appointment notifications are disabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.EMPLOYEE)
        val settings = NotificationSettings.stub(
            userId = userId,
            personal = PersonalNotifications.stub(appointments = false, reminders = false),
            business = BusinessNotifications.stub(appointments = false, reminders = false, schedule = false),
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = false),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should send account notifications even when appointment notifications are disabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        val settings = NotificationSettings.stub(
            userId = userId,
            personal = PersonalNotifications.stub(appointments = false, reminders = false),
            business = BusinessNotifications.stub(appointments = false, reminders = false, schedule = false),
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = false),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns "user@example.com"
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should email account notifications even when the email channel is disabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = true),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns "user@example.com"
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            coEvery { pushSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 1) { fixture.pushSender.send(userId, notification) }
    }

    @Test
    fun `should email account notifications once when the email channel is also enabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true)),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns "user@example.com"
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
    }

    @Test
    fun `should send account notifications through Telegram when the email is a placeholder`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = false),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns PlaceholderEmail.forTelegramUser(123456789)
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            coEvery { telegramSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.telegramSender.send(userId, notification) }
    }

    @Test
    fun `should not send a notification that needs a real email when the email is a placeholder`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val settings = channelsOn(userId, *CommunicationChannel.entries.toTypedArray())
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns PlaceholderEmail.forTelegramUser(123456789)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notificationThatNeedsRealEmail())

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should send a notification that needs a real email to a user who has one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationThatNeedsRealEmail()
        val settings = channelsOn(userId, CommunicationChannel.PUSH_NOTIFICATIONS)
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns "user@example.com"
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            coEvery { pushSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 1) { fixture.pushSender.send(userId, notification) }
    }

    @Test
    fun `should send account notifications through Telegram when no email is stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        val settings = NotificationSettings.stub(userId = userId, channels = emptyList())
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns null
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            coEvery { telegramSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        coVerify(exactly = 1) { fixture.telegramSender.send(userId, notification) }
    }

    @Test
    fun `should send account notifications through Telegram once when its channel is also on`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = true),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns PlaceholderEmail.forTelegramUser(123456789)
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            coEvery { telegramSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        coVerify(exactly = 1) { fixture.telegramSender.send(userId, notification) }
    }

    @Test
    fun `should not send account notifications through Telegram that is off for a real email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = false),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.getEmail(userId) } returns "user@example.com"
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
    }

    @Test
    fun `should not send appointment notifications through Telegram that is off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams()
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = false),
            ),
        )
        coEvery { fixture.notificationDataSource.getByUserId(userId) } returns settings

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.targetDataSource.getEmail(any()) }
    }

    @Test
    fun `should read the email of an account notification inside the settings transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.ACCOUNT)
        var readInTransaction = false
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns
                NotificationSettings.stub(userId = userId, channels = emptyList())
            coEvery { targetDataSource.getEmail(userId) } coAnswers {
                readInTransaction = transactionManager.isInTransaction()
                "user@example.com"
            }
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        assertTrue(readInTransaction)
    }

    @Test
    fun `should not email employee notifications when the email channel is disabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.EMPLOYEE)
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = true),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { pushSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 1) { fixture.pushSender.send(userId, notification) }
    }

    @Test
    fun `should still deliver through other channels when email delivery fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams()
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = true),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { emailSender.send(userId, notification) } returns Result.failure(IllegalStateException("bounced"))
            coEvery { pushSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.pushSender.send(userId, notification) }
    }

    @Test
    fun `should not send employee notifications through disabled channels`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams().copyWithType(NotificationType.EMPLOYEE)
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = false),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = false),
            ),
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should drop the notification when the user has no settings because the account was deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns null
        }

        whenn()
        val result = fixture.sut.invoke(userId, notificationParams())

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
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
        fixture.sut.invoke(userId, notificationParams())

        then()
        assertTrue(readInTransaction)
    }

    @Test
    fun `should send through channels outside the settings read transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams()
        val settings = NotificationSettings.stub(
            userId = userId,
            channels = listOf(NotificationChannelSettings.stub(channel = CommunicationChannel.EMAIL, enabled = true)),
        )
        var sentInTransaction = true
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { emailSender.send(userId, notification) } coAnswers {
                sentInTransaction = transactionManager.isInTransaction()
                Result.success(Unit)
            }
        }

        whenn()
        fixture.sut.invoke(userId, notification)

        then()
        assertFalse(sentInTransaction)
    }

    @Test
    fun `should send a priority notification only through the enabled priority channels the user can be reached on`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val notification = priorityNotification()
            val settings = channelsOn(
                userId,
                CommunicationChannel.EMAIL,
                CommunicationChannel.TELEGRAM,
                CommunicationChannel.PUSH_NOTIFICATIONS,
            )
            with(fixture) {
                coEvery { notificationDataSource.getByUserId(userId) } returns settings
                coEvery { targetDataSource.hasTelegram(userId) } returns true
                coEvery { deviceDataSource.getByUserId(userId) } returns listOf(Device.stub(notificationToken = "fid"))
                coEvery { telegramSender.send(userId, notification) } returns Result.success(Unit)
                coEvery { pushSender.send(userId, notification) } returns Result.success(Unit)
            }

            whenn()
            val result = fixture.sut.invoke(userId, notification)

            then()
            assertTrue(result.isSuccess)
            coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
            coVerify(exactly = 1) { fixture.telegramSender.send(userId, notification) }
            coVerify(exactly = 1) { fixture.pushSender.send(userId, notification) }
        }

    @Test
    fun `should skip an enabled priority channel the user cannot be reached on when another one can`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = priorityNotification()
        val settings = channelsOn(
            userId,
            CommunicationChannel.EMAIL,
            CommunicationChannel.TELEGRAM,
            CommunicationChannel.PUSH_NOTIFICATIONS,
        )
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { targetDataSource.hasTelegram(userId) } returns false
            coEvery { deviceDataSource.getByUserId(userId) } returns listOf(Device.stub(notificationToken = "fid"))
            coEvery { pushSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 1) { fixture.pushSender.send(userId, notification) }
    }

    @Test
    fun `should send a priority notification by email when no priority channel is enabled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = priorityNotification()
        val settings = channelsOn(userId, CommunicationChannel.EMAIL)
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should send a priority notification by email when the enabled priority channels cannot reach the user`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val userId = Uuid.random()
            val notification = priorityNotification()
            val settings = channelsOn(
                userId,
                CommunicationChannel.EMAIL,
                CommunicationChannel.TELEGRAM,
                CommunicationChannel.PUSH_NOTIFICATIONS,
            )
            with(fixture) {
                coEvery { notificationDataSource.getByUserId(userId) } returns settings
                coEvery { targetDataSource.hasTelegram(userId) } returns false
                coEvery { deviceDataSource.getByUserId(userId) } returns listOf(Device.stub(notificationToken = null))
                coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            }

            whenn()
            val result = fixture.sut.invoke(userId, notification)

            then()
            assertTrue(result.isSuccess)
            coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
            coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
            coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
        }

    @Test
    fun `should not look up push devices or Telegram for a notification without priority channels`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val notification = notificationParams()
        val settings = channelsOn(userId, CommunicationChannel.EMAIL, CommunicationChannel.PUSH_NOTIFICATIONS)
        with(fixture) {
            coEvery { notificationDataSource.getByUserId(userId) } returns settings
            coEvery { emailSender.send(userId, notification) } returns Result.success(Unit)
            coEvery { pushSender.send(userId, notification) } returns Result.success(Unit)
        }

        whenn()
        val result = fixture.sut.invoke(userId, notification)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.emailSender.send(userId, notification) }
        coVerify(exactly = 1) { fixture.pushSender.send(userId, notification) }
        coVerify(exactly = 0) { fixture.deviceDataSource.getByUserId(any()) }
        coVerify(exactly = 0) { fixture.targetDataSource.hasTelegram(any()) }
    }

    private fun priorityNotification(): NotificationParameters {
        return NotificationParameters(
            type = NotificationType.PERSONAL_REMINDER,
            push = { PushNotification("Title", "Subtitle", PushSubject("key", emptyMap())) },
            email = { EmailNotification(subject = "Subject", body = "Body") },
            text = { TextNotification(text = "Text") },
            priorityChannels = FREE_CHANNELS,
        )
    }

    private fun channelsOn(userId: Uuid, vararg enabled: CommunicationChannel): NotificationSettings {
        return NotificationSettings.stub(
            userId = userId,
            channels = CommunicationChannel.entries.map { channel ->
                NotificationChannelSettings.stub(channel = channel, enabled = channel in enabled)
            },
        )
    }

    private fun allChannelsOn(
        personal: PersonalNotifications = PersonalNotifications.DEFAULT,
        business: BusinessNotifications = BusinessNotifications.DEFAULT,
    ): NotificationSettings {
        return NotificationSettings.stub(
            channels = listOf(
                NotificationChannelSettings.stub(channel = CommunicationChannel.TELEGRAM, enabled = true),
                NotificationChannelSettings.stub(channel = CommunicationChannel.PUSH_NOTIFICATIONS, enabled = true),
            ),
            personal = personal,
            business = business,
        )
    }

    private suspend fun SutFixture.pushesWith(type: NotificationType, settings: NotificationSettings): Boolean {
        val userId = settings.userId
        val notification = notificationParams().copyWithType(type)
        var pushed = false
        coEvery { notificationDataSource.getByUserId(userId) } returns settings
        coEvery { telegramSender.send(userId, notification) } returns Result.success(Unit)
        coEvery { pushSender.send(userId, notification) } answers {
            pushed = true
            Result.success(Unit)
        }
        sut.invoke(userId, notification).getOrThrow()
        return pushed
    }

    @Test
    fun `should send personal reminders by default`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn()

        whenn()
        val pushed = fixture.pushesWith(NotificationType.PERSONAL_REMINDER, settings)

        then()
        assertTrue(pushed)
    }

    @Test
    fun `should not send personal reminders while they are off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn(personal = PersonalNotifications.stub(reminders = false))

        whenn()
        val pushed = fixture.pushesWith(NotificationType.PERSONAL_REMINDER, settings)

        then()
        assertFalse(pushed)
    }

    @Test
    fun `should send personal appointment notifications while only personal reminders are off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn(personal = PersonalNotifications.stub(reminders = false))

        whenn()
        val pushed = fixture.pushesWith(NotificationType.PERSONAL_APPOINTMENT, settings)

        then()
        assertTrue(pushed)
    }

    @Test
    fun `should send business appointment notifications by default`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn()

        whenn()
        val pushed = fixture.pushesWith(NotificationType.BUSINESS_APPOINTMENT, settings)

        then()
        assertTrue(pushed)
    }

    @Test
    fun `should not send business appointment notifications while they are off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn(business = BusinessNotifications.stub(appointments = false))

        whenn()
        val pushed = fixture.pushesWith(NotificationType.BUSINESS_APPOINTMENT, settings)

        then()
        assertFalse(pushed)
    }

    @Test
    fun `should keep sending business appointment notifications while personal ones are off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn(personal = PersonalNotifications.stub(appointments = false, reminders = false))

        whenn()
        val pushed = fixture.pushesWith(NotificationType.BUSINESS_APPOINTMENT, settings)

        then()
        assertTrue(pushed)
    }

    @Test
    fun `should not send business reminders by default`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn()

        whenn()
        val pushed = fixture.pushesWith(NotificationType.BUSINESS_REMINDER, settings)

        then()
        assertFalse(pushed)
    }

    @Test
    fun `should send business reminders once they are on`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn(business = BusinessNotifications.stub(reminders = true))

        whenn()
        val pushed = fixture.pushesWith(NotificationType.BUSINESS_REMINDER, settings)

        then()
        assertTrue(pushed)
    }

    @Test
    fun `should not send the business schedule by default`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn()

        whenn()
        val pushed = fixture.pushesWith(NotificationType.BUSINESS_SCHEDULE, settings)

        then()
        assertFalse(pushed)
    }

    @Test
    fun `should send the business schedule once it is turned on`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val settings = allChannelsOn(business = BusinessNotifications.stub(schedule = true))

        whenn()
        val pushed = fixture.pushesWith(NotificationType.BUSINESS_SCHEDULE, settings)

        then()
        assertTrue(pushed)
    }

    private fun notificationThatMustBeEmailed(): NotificationParameters {
        return NotificationParameters(
            type = NotificationType.ACCOUNT,
            push = { PushNotification("Title", "Subtitle", PushSubject("key", emptyMap())) },
            email = { EmailNotification(subject = "Subject", body = "Body") },
            text = { TextNotification(text = "Text") },
            mustBeEmailed = true,
        )
    }

    private suspend fun SutFixture.sendMustBeEmailed(
        emailed: Result<Unit>,
        address: String = "user@example.com",
    ): Result<Unit> {
        val userId = Uuid.random()
        val pushOnly = channelsOn(userId, CommunicationChannel.PUSH_NOTIFICATIONS)
        coEvery { notificationDataSource.getByUserId(userId) } returns pushOnly
        coEvery { targetDataSource.getEmail(userId) } returns address
        coEvery { emailSender.send(userId, any()) } returns emailed
        coEvery { telegramSender.send(userId, any()) } returns Result.success(Unit)
        coEvery { pushSender.send(userId, any()) } returns Result.success(Unit)
        return sut.invoke(userId, notificationThatMustBeEmailed())
    }

    @Test
    fun `should fail before the other channels when a notice that must be emailed isn't`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val outage = IllegalStateException("mail provider unreachable")

        whenn()
        val result = fixture.sendMustBeEmailed(emailed = Result.failure(outage))

        then()
        assertSame(outage, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.pushSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
    }

    @Test
    fun `should send a notice that must be emailed once per channel, by email first`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sendMustBeEmailed(emailed = Result.success(Unit))

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.emailSender.send(any(), any())
            fixture.pushSender.send(any(), any())
        }
        coVerify(exactly = 1) { fixture.emailSender.send(any(), any()) }
        coVerify(exactly = 1) { fixture.pushSender.send(any(), any()) }
        coVerify(exactly = 0) { fixture.telegramSender.send(any(), any()) }
    }

    @Test
    fun `should go on with the other channels when the address can never receive the notice`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sendMustBeEmailed(emailed = Result.failure(EmailSendError.Undeliverable()))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.pushSender.send(any(), any()) }
    }

    @Test
    fun `should send a notice that must be emailed by push and Telegram without a real address`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sendMustBeEmailed(Result.success(Unit), address = PlaceholderEmail.forTelegramUser(1))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.pushSender.send(any(), any()) }
        coVerify(exactly = 1) { fixture.telegramSender.send(any(), any()) }
    }
}
