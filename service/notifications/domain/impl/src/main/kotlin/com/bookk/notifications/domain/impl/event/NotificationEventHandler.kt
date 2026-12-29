package com.bookk.notifications.domain.impl.event

import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.data.eventstreaming.registerResultReceiver
import com.bookk.notifications.domain.api.CreateDeviceEntry
import com.bookk.notifications.domain.api.DeleteDeviceByUUID
import com.bookk.notifications.domain.api.DeleteUserNotificationData
import com.bookk.notifications.domain.impl.ClearPushNotificationToken
import com.bookk.notifications.domain.impl.UpdateDeviceLanguage
import com.bookk.notifications.domain.impl.UpdateTargetInformation
import com.bookk.notifications.domain.impl.UpdateTargetInformation.Target
import com.bookk.notifications.domain.impl.notification.NotificationParameters
import com.bookk.notifications.domain.impl.notification.SendDataPush
import com.bookk.notifications.domain.impl.notification.SendNotification
import com.bookk.notifications.domain.impl.notification.renderer.account.notification
import com.bookk.notifications.domain.impl.notification.renderer.appointment.notification
import com.bookk.notifications.domain.impl.notification.renderer.appointment.push
import com.bookk.notifications.domain.impl.notification.renderer.employee.notification
import com.bookk.notifications.domain.impl.telegram.TelegramConfirmationChat
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.auth.client.AuthEvent
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.user.client.api.event.UserEvent
import kotlinx.coroutines.CoroutineScope
import kotlin.uuid.Uuid

internal class NotificationEventHandler(
    private val consumer: StandardEventConsumer,
    private val createDeviceEntry: CreateDeviceEntry,
    private val deleteDeviceByUUID: DeleteDeviceByUUID,
    private val updateTargetInformation: UpdateTargetInformation,
    private val updateDeviceLanguage: UpdateDeviceLanguage,
    private val clearPushNotificationToken: ClearPushNotificationToken,
    private val sendNotification: SendNotification,
    private val sendDataPush: SendDataPush,
    private val deleteUserNotificationData: DeleteUserNotificationData,
    private val telegramConfirmationChat: TelegramConfirmationChat,
) : EventHandler {
    override fun start(scope: CoroutineScope) {
        consumer
            .registerResultReceiver(AuthEvent.DeviceCreated.TOPIC) { event: AuthEvent.DeviceCreated ->
                createDeviceEntry(event.deviceUuid, event.authId, event.userId, event.language, event.occurredAt)
            }
            .registerResultReceiver(AuthEvent.UserDeleted.TOPIC) { event: AuthEvent.UserDeleted ->
                deleteUserNotificationData(event.userId)
            }
            .registerResultReceiver(AuthEvent.DeviceLanguageUpdated.TOPIC) { event: AuthEvent.DeviceLanguageUpdated ->
                require(event.authId != Uuid.NIL) { "DeviceLanguageUpdated requires authId" }
                updateDeviceLanguage(event.authId, event.deviceUuid, event.language, event.occurredAt)
            }
            .registerResultReceiver(AuthEvent.DeviceDeleted.TOPIC) { event: AuthEvent.DeviceDeleted ->
                require(event.authId != Uuid.NIL) { "DeviceDeleted requires authId" }
                deleteDeviceByUUID(event.authId, event.deviceUuid, event.occurredAt)
            }
            .registerResultReceiver(AuthEvent.DeviceSignedOut.TOPIC) { event: AuthEvent.DeviceSignedOut ->
                clearPushNotificationToken(event.authId, event.deviceUuid, event.signedOutAt)
            }
            .registerResultReceiver(
                AuthEvent.TelegramActionConfirmed.TOPIC,
            ) { event: AuthEvent.TelegramActionConfirmed ->
                telegramConfirmationChat.markConfirmed(event.userId, event.challengeId)
            }
            .registerResultReceiver(AuthEvent.AccountDormancyWarning.TOPIC) { event: AuthEvent.AccountDormancyWarning ->
                sendNotification(event.userId, event.notification)
            }
            .registerResultReceiver(
                AuthEvent.AccountDeletionScheduled.TOPIC,
            ) { event: AuthEvent.AccountDeletionScheduled ->
                sendNotification(event.userId, event.notification)
            }
            .registerResultReceiver(
                AuthEvent.AccountDeletionCancelled.TOPIC,
            ) { event: AuthEvent.AccountDeletionCancelled ->
                sendNotification(event.userId, event.notification)
            }
            .registerResultReceiver(AuthEvent.AccountRecoveryOpened.TOPIC) { event: AuthEvent.AccountRecoveryOpened ->
                sendNotification(event.userId, event.notification)
            }
            .registerResultReceiver(AuthEvent.AccountRecovered.TOPIC) { event: AuthEvent.AccountRecovered ->
                sendNotification(event.userId, event.notification)
            }
            .registerResultReceiver(UserEvent.DataExportReady.TOPIC) { event: UserEvent.DataExportReady ->
                sendNotification(event.userId, event.notification)
            }
            .registerResultReceiver(
                UserEvent.LegalDocumentAnnounced.TOPIC,
            ) { event: UserEvent.LegalDocumentAnnounced ->
                sendNotification(event.userId, event.notification)
            }
            .registerResultReceiver(BusinessEvent.ExportReady.TOPIC) { event: BusinessEvent.ExportReady ->
                sendNotification(event.ownerUserId, event.notification)
            }
            .registerResultReceiver(UserEvent.Updated.TOPIC) { event: UserEvent.Updated ->
                updateTargetInformation(event.userId, event.targets(), event.updatedAt)
            }
            .registerResultReceiver(AppointmentEvent.RequestCreated.TOPIC) { event: AppointmentEvent.RequestCreated ->
                sendNotification(event.employeeUserId, event.notification)
            }
            .registerResultReceiver(AppointmentEvent.RequestResolved.TOPIC) { event: AppointmentEvent.RequestResolved ->
                sendDataPush(event.employeeUserId, event.push)
            }
            .registerResultReceiver(AppointmentEvent.RequestApproved.TOPIC) { event: AppointmentEvent.RequestApproved ->
                notifyClient(event.clientUserId, event.notification)
            }
            .registerResultReceiver(AppointmentEvent.RequestRejected.TOPIC) { event: AppointmentEvent.RequestRejected ->
                notifyClient(event.clientUserId, event.notification)
            }
            .registerResultReceiver(AppointmentEvent.RequestUpdated.TOPIC) { event: AppointmentEvent.RequestUpdated ->
                sendNotification(event.clientUserId, event.notification)
            }
            .registerResultReceiver(AppointmentEvent.Cancelled.TOPIC) { event: AppointmentEvent.Cancelled ->
                notifyClient(event.clientUserId, event.notification)
            }
            .registerResultReceiver(
                AppointmentEvent.CancelledForDeletedClient.TOPIC,
            ) { event: AppointmentEvent.CancelledForDeletedClient ->
                sendNotification(event.employeeUserId, event.notification)
            }
            .registerResultReceiver(
                AppointmentEvent.LeftWithoutEmployee.TOPIC,
            ) { event: AppointmentEvent.LeftWithoutEmployee ->
                sendNotification(event.recipientUserId, event.notification)
            }
            .registerResultReceiver(AppointmentEvent.Reassigned.TOPIC) { event: AppointmentEvent.Reassigned ->
                sendNotification(event.recipientUserId, event.notification)
            }
            .registerResultReceiver(AppointmentEvent.Changed.TOPIC) { event: AppointmentEvent.Changed ->
                sendNotification(event.clientUserId, event.notification)
            }
            .registerResultReceiver(AppointmentEvent.Reminder.TOPIC) { event: AppointmentEvent.Reminder ->
                sendNotification(event.clientUserId, event.notification)
            }
            .registerResultReceiver(
                AppointmentEvent.EmployeeReminder.TOPIC,
            ) { event: AppointmentEvent.EmployeeReminder ->
                sendNotification(event.employeeUserId, event.notification)
            }
            .registerResultReceiver(
                AppointmentEvent.EmployeeDaySummary.TOPIC,
            ) { event: AppointmentEvent.EmployeeDaySummary ->
                sendNotification(event.employeeUserId, event.notification)
            }
            .registerResultReceiver(
                BusinessEvent.EmployeeInvitationRedeemed.TOPIC,
            ) { event: BusinessEvent.EmployeeInvitationRedeemed ->
                sendNotification(event.inviterUserId, event.notification)
            }
            .registerResultReceiver(BusinessEvent.EmployeeLeaving.TOPIC) { event: BusinessEvent.EmployeeLeaving ->
                sendNotification(event.recipientUserId, event.notification)
            }
            .registerResultReceiver(BusinessEvent.EmployeeStaying.TOPIC) { event: BusinessEvent.EmployeeStaying ->
                sendNotification(event.recipientUserId, event.notification)
            }
            .start(scope)
    }

    private fun UserEvent.Updated.targets(): List<Target> {
        return listOfNotNull(Target.Email(email), telegramUserId?.let(Target::Telegram))
    }

    private suspend fun notifyClient(clientUserId: Uuid?, notification: NotificationParameters): Result<Unit> {
        return clientUserId?.let { sendNotification(it, notification) } ?: Result.success(Unit)
    }
}
