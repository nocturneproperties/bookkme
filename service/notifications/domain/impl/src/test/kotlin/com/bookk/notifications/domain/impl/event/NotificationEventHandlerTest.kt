package com.bookk.notifications.domain.impl.event

import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.CreateDeviceEntry
import com.bookk.notifications.domain.api.DeleteDeviceByUUID
import com.bookk.notifications.domain.api.DeleteUserNotificationData
import com.bookk.notifications.domain.api.entity.CommunicationChannel
import com.bookk.notifications.domain.impl.ClearPushNotificationToken
import com.bookk.notifications.domain.impl.UpdateDeviceLanguage
import com.bookk.notifications.domain.impl.UpdateTargetInformation
import com.bookk.notifications.domain.impl.notification.DataPush
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.notifications.domain.impl.notification.SendDataPush
import com.bookk.notifications.domain.impl.notification.SendNotification
import com.bookk.notifications.domain.impl.telegram.TelegramConfirmationChat
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.auth.client.AuthEvent
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.user.client.api.event.UserEvent
import com.bookk.user.domain.api.entity.LegalDocument
import com.bookk.user.domain.api.entity.LegalDocumentChanges
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class NotificationEventHandlerTest {

    private class SutFixture {
        val consumer = mockk<StandardEventConsumer>()
        val createDeviceEntry = mockk<CreateDeviceEntry>()
        val deleteDeviceByUUID = mockk<DeleteDeviceByUUID>()
        val updateTargetInformation = mockk<UpdateTargetInformation>()
        val updateDeviceLanguage = mockk<UpdateDeviceLanguage>()
        val clearPushNotificationToken = mockk<ClearPushNotificationToken>()
        val sendNotification = mockk<SendNotification>()
        val sendDataPush = mockk<SendDataPush>()
        val deleteUserNotificationData = mockk<DeleteUserNotificationData>()
        val telegramConfirmationChat = mockk<TelegramConfirmationChat>()
        val receivers = mutableMapOf<String, suspend (Any) -> Unit>()
        val sut = NotificationEventHandler(
            consumer,
            createDeviceEntry,
            deleteDeviceByUUID,
            updateTargetInformation,
            updateDeviceLanguage,
            clearPushNotificationToken,
            sendNotification,
            sendDataPush,
            deleteUserNotificationData,
            telegramConfirmationChat,
        )

        @Suppress("UNCHECKED_CAST")
        fun start(scope: CoroutineScope) {
            every {
                consumer.registerReceiver<EventStreaming.Event<String>>(any(), any(), any())
            } answers {
                receivers[firstArg()] = thirdArg<suspend (Nothing) -> Unit>() as suspend (Any) -> Unit
                consumer
            }
            every { consumer.start(any()) } returns Job()
            sut.start(scope)
        }

        suspend fun dispatch(topic: String, event: Any) {
            val receiver = requireNotNull(receivers[topic]) { "No receiver registered for topic $topic" }
            receiver(event)
        }
    }

    @Test
    fun `should subscribe to employee invitation topics`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.start(this)

        then()
        assertTrue(fixture.receivers.containsKey(BusinessEvent.EmployeeInvitationRedeemed.TOPIC))
    }

    @Test
    fun `should notify the inviter when an invitation is redeemed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = BusinessEvent.EmployeeInvitationRedeemed(
            inviterUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            employeeName = "Alice",
            businessId = Uuid.random(),
            businessName = "Barbershop",
            employeeId = Uuid.random(),
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(BusinessEvent.EmployeeInvitationRedeemed.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.inviterUserId, any()) }
        coVerify(exactly = 0) { fixture.sendNotification.invoke(event.employeeUserId, any()) }
        assertEquals(NotificationType.EMPLOYEE, params.captured.type)
    }

    @Test
    fun `should tell the recipient when an employee is leaving`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = BusinessEvent.EmployeeLeaving(
            recipientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            employeeId = Uuid.random(),
            employeeName = "Alice",
            businessId = Uuid.random(),
            businessName = "Barbershop",
            leavesAt = Instant.fromEpochMilliseconds(0),
            timeZone = TimeZone.UTC,
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(BusinessEvent.EmployeeLeaving.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.recipientUserId, any()) }
        coVerify(exactly = 0) { fixture.sendNotification.invoke(event.employeeUserId, any()) }
        assertEquals(NotificationType.BUSINESS_APPOINTMENT, params.captured.type)
    }

    @Test
    fun `should tell the recipient when an employee is staying`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = BusinessEvent.EmployeeStaying(
            recipientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            employeeId = Uuid.random(),
            employeeName = "Alice",
            businessId = Uuid.random(),
            businessName = "Barbershop",
        )
        coEvery { fixture.sendNotification.invoke(any(), any()) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(BusinessEvent.EmployeeStaying.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.recipientUserId, any()) }
        coVerify(exactly = 0) { fixture.sendNotification.invoke(event.employeeUserId, any()) }
    }

    private fun userUpdated(telegramUserId: Long?): UserEvent.Updated {
        return UserEvent.Updated(
            userId = Uuid.random(),
            name = "Ann",
            lastName = "Lee",
            email = "ann@example.com",
            phone = null,
            updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
            telegramUserId = telegramUserId,
            telegramUsername = null,
        )
    }

    @Test
    fun `should update the email and Telegram targets of a user who signed up with Telegram`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = userUpdated(telegramUserId = 123456789)
        val targets = slot<List<UpdateTargetInformation.Target>>()
        coEvery {
            fixture.updateTargetInformation(event.userId, capture(targets), event.updatedAt)
        } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(UserEvent.Updated.TOPIC, event)

        then()
        val (email, telegram) = targets.captured
        assertEquals("ann@example.com", (email as UpdateTargetInformation.Target.Email).newEmail)
        assertEquals(123456789L, (telegram as UpdateTargetInformation.Target.Telegram).telegramUserId)
    }

    @Test
    fun `should update only the email target of a user without a Telegram user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = userUpdated(telegramUserId = null)
        val targets = slot<List<UpdateTargetInformation.Target>>()
        coEvery {
            fixture.updateTargetInformation(event.userId, capture(targets), event.updatedAt)
        } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(UserEvent.Updated.TOPIC, event)

        then()
        val email = targets.captured.single() as UpdateTargetInformation.Target.Email
        assertEquals("ann@example.com", email.newEmail)
    }

    private val from = Instant.fromEpochMilliseconds(1_700_000_000_000)
    private val to = Instant.fromEpochMilliseconds(1_700_003_600_000)

    @Test
    fun `should notify nobody when a cancelled appointment's client has no account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AppointmentEvent.Cancelled(
            clientUserId = null,
            employeeUserId = Uuid.random(),
            from = from,
            to = to,
            timeZone = TimeZone.UTC,
            businessName = "Salon",
            price = "10 USD",
            reason = "changed plans",
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
        )
        fixture.start(this)

        whenn()
        fixture.dispatch(AppointmentEvent.Cancelled.TOPIC, event)

        then()
        coVerify(exactly = 0) { fixture.sendNotification.invoke(any(), any()) }
    }

    @Test
    fun `should warn the user whose account is about to be deleted for inactivity`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AuthEvent.AccountDormancyWarning(
            userId = Uuid.random(),
            deletesAt = Instant.parse("2029-03-05T14:30:00Z"),
            final = false,
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AuthEvent.AccountDormancyWarning.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.userId, any()) }
        assertEquals(NotificationType.ACCOUNT, params.captured.type)
    }

    @Test
    fun `should tell the user when their account will be deleted at their request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AuthEvent.AccountDeletionScheduled(
            userId = Uuid.random(),
            deletesAt = Instant.parse("2026-12-03T10:00:00Z"),
            reminder = false,
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AuthEvent.AccountDeletionScheduled.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.userId, any()) }
        assertEquals(NotificationType.ACCOUNT, params.captured.type)
    }

    @Test
    fun `should send only a data push to the employee when an appointment request is resolved`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AppointmentEvent.RequestResolved(requestId = Uuid.random(), employeeUserId = Uuid.random())
        val push = slot<DataPush>()
        coEvery { fixture.sendDataPush(event.employeeUserId, capture(push)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AppointmentEvent.RequestResolved.TOPIC, event)

        then()
        assertEquals(event.requestId.toString(), push.captured.data["appointmentRequestId"])
        assertEquals(NotificationType.BUSINESS_APPOINTMENT, push.captured.type)
        coVerify(exactly = 0) { fixture.sendNotification.invoke(any(), any()) }
    }

    @Test
    fun `should tell the user their account deletion was cancelled`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AuthEvent.AccountDeletionCancelled(userId = Uuid.random())
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AuthEvent.AccountDeletionCancelled.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.userId, any()) }
        assertEquals(NotificationType.ACCOUNT, params.captured.type)
    }

    @Test
    fun `should tell the user to update the app and restore access`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AuthEvent.AccountRecoveryOpened(Uuid.random(), Instant.parse("2027-01-02T10:30:00Z"))
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AuthEvent.AccountRecoveryOpened.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.userId, any()) }
        assertEquals("account.recovery_opened", params.captured.push(Language.EN).subject.data.get("type"))
    }

    @Test
    fun `should tell the user that access to their account was restored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AuthEvent.AccountRecovered(userId = Uuid.random())
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AuthEvent.AccountRecovered.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.userId, any()) }
        assertEquals("account.access_restored", params.captured.push(Language.EN).subject.data.get("type"))
    }

    @Test
    fun `should tell the user their personal data export is ready`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = UserEvent.DataExportReady(userId = Uuid.random(), expiresAt = Instant.parse("2026-11-06T14:30:00Z"))
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(UserEvent.DataExportReady.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.userId, any()) }
        assertEquals(NotificationType.ACCOUNT, params.captured.type)
    }

    @Test
    fun `should tell the owner their business data export is ready`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = BusinessEvent.ExportReady(
            businessId = Uuid.random(),
            ownerUserId = Uuid.random(),
            expiresAt = Instant.parse("2026-11-06T14:30:00Z"),
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(BusinessEvent.ExportReady.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.ownerUserId, any()) }
        assertEquals(NotificationType.ACCOUNT, params.captured.type)
    }

    @Test
    fun `should scope device updates and deletion to the event account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val authId = Uuid.random()
        val deviceUuid = Uuid.random()
        coEvery { fixture.updateDeviceLanguage(authId, deviceUuid, Language.UK, any()) } returns Result.success(Unit)
        coEvery { fixture.deleteDeviceByUUID(authId, deviceUuid, any()) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(
            AuthEvent.DeviceLanguageUpdated.TOPIC,
            AuthEvent.DeviceLanguageUpdated(deviceUuid, Language.UK, authId = authId),
        )
        fixture.dispatch(AuthEvent.DeviceDeleted.TOPIC, AuthEvent.DeviceDeleted(deviceUuid, authId = authId))

        then()
        coVerify(exactly = 1) { fixture.updateDeviceLanguage(authId, deviceUuid, Language.UK, any()) }
        coVerify(exactly = 1) { fixture.deleteDeviceByUUID(authId, deviceUuid, any()) }
    }

    @Test
    fun `should reject legacy device events without an account instead of touching another account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deviceUuid = Uuid.random()
        fixture.start(this)

        whenn()
        val update = runSuspendCatching {
            fixture.dispatch(
                AuthEvent.DeviceLanguageUpdated.TOPIC,
                AuthEvent.DeviceLanguageUpdated(deviceUuid, Language.UK),
            )
        }
        val deletion = runSuspendCatching {
            fixture.dispatch(AuthEvent.DeviceDeleted.TOPIC, AuthEvent.DeviceDeleted(deviceUuid))
        }

        then()
        assertTrue(update.exceptionOrNull() is IllegalArgumentException)
        assertTrue(deletion.exceptionOrNull() is IllegalArgumentException)
        coVerify(exactly = 0) { fixture.updateDeviceLanguage(any(), any(), any(), any()) }
        coVerify(exactly = 0) { fixture.deleteDeviceByUUID(any(), any(), any()) }
    }

    @Test
    fun `should clear the push token of a device that signed out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AuthEvent.DeviceSignedOut(
            authId = Uuid.random(),
            deviceUuid = Uuid.random(),
            signedOutAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
        )
        coEvery {
            fixture.clearPushNotificationToken(event.authId, event.deviceUuid, event.signedOutAt)
        } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AuthEvent.DeviceSignedOut.TOPIC, event)

        then()
        coVerify(exactly = 1) {
            fixture.clearPushNotificationToken(event.authId, event.deviceUuid, event.signedOutAt)
        }
    }

    @Test
    fun `should mark the Telegram message confirmed when the user confirms the action`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AuthEvent.TelegramActionConfirmed(userId = Uuid.random(), challengeId = "0123456789abcdef")
        coEvery { fixture.telegramConfirmationChat.markConfirmed(event.userId, event.challengeId) } returns
            Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AuthEvent.TelegramActionConfirmed.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.telegramConfirmationChat.markConfirmed(event.userId, event.challengeId) }
    }

    @Test
    fun `should remind the client of an upcoming appointment`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AppointmentEvent.Reminder(
            clientUserId = Uuid.random(),
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2027-03-11T10:00:00Z"),
            to = Instant.parse("2027-03-11T11:00:00Z"),
            timeZone = TimeZone.UTC,
            businessName = "Salon",
            address = "Main street 1",
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AppointmentEvent.Reminder.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.clientUserId, any()) }
        assertEquals(NotificationType.PERSONAL_REMINDER, params.captured.type)
    }

    @Test
    fun `should remind the employee of their next appointment preferring push and Telegram`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AppointmentEvent.EmployeeReminder(
            employeeUserId = Uuid.random(),
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2027-03-11T10:00:00Z"),
            to = Instant.parse("2027-03-11T11:00:00Z"),
            timeZone = TimeZone.UTC,
            businessName = "Salon",
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AppointmentEvent.EmployeeReminder.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.employeeUserId, any()) }
        assertEquals(NotificationType.BUSINESS_REMINDER, params.captured.type)
        assertEquals(
            setOf(CommunicationChannel.PUSH_NOTIFICATIONS, CommunicationChannel.TELEGRAM),
            params.captured.priorityChannels,
        )
    }

    @Test
    fun `should send the employee tomorrow's schedule preferring push and Telegram`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = AppointmentEvent.EmployeeDaySummary(
            employeeUserId = Uuid.random(),
            businessId = Uuid.random(),
            businessName = "Salon",
            timeZone = TimeZone.UTC,
            date = LocalDate(2027, 3, 11),
            appointmentCount = 3,
            firstStart = Instant.parse("2027-03-11T09:00:00Z"),
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(AppointmentEvent.EmployeeDaySummary.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.employeeUserId, any()) }
        assertEquals(NotificationType.BUSINESS_SCHEDULE, params.captured.type)
        assertEquals(
            setOf(CommunicationChannel.PUSH_NOTIFICATIONS, CommunicationChannel.TELEGRAM),
            params.captured.priorityChannels,
        )
    }

    @Test
    fun `should tell the user about an announced legal document`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = UserEvent.LegalDocumentAnnounced(
            userId = Uuid.random(),
            document = LegalDocument.TERMS_OF_SERVICE,
            version = "2027-03-01",
            url = "https://bookkme.com/terms/2027-03-01",
            effectiveAt = Instant.parse("2027-03-01T00:00:00Z"),
            changes = LegalDocumentChanges.stub(),
        )
        val params = slot<NotificationParameters>()
        coEvery { fixture.sendNotification.invoke(any(), capture(params)) } returns Result.success(Unit)
        fixture.start(this)

        whenn()
        fixture.dispatch(UserEvent.LegalDocumentAnnounced.TOPIC, event)

        then()
        coVerify(exactly = 1) { fixture.sendNotification.invoke(event.userId, any()) }
        assertEquals("legal_document:TERMS_OF_SERVICE", params.captured.push(Language.EN).subject.key)
    }
}
