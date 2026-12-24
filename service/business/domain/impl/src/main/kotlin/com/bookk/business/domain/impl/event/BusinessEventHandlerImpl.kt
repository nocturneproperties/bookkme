package com.bookk.business.domain.impl.event

import com.bookk.business.domain.api.business.entity.BusinessDemo
import com.bookk.business.domain.api.business.operation.DeleteBusiness
import com.bookk.business.domain.api.business.operation.EndBusinessDemo
import com.bookk.business.domain.api.business.operation.SeedDemoBusiness
import com.bookk.business.domain.api.client.operation.RecordClientVisit
import com.bookk.business.domain.api.employee.operation.UpdateEmployeeDeparture
import com.bookk.business.domain.api.user.operation.DeleteUserBusinessData
import com.bookk.business.domain.api.user.operation.SyncUserProfile
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.data.eventstreaming.registerResultReceiver
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.auth.client.AuthEvent
import com.bookk.server.user.client.api.event.UserEvent
import kotlinx.coroutines.CoroutineScope

internal class BusinessEventHandlerImpl(
    private val consumer: StandardEventConsumer,
    private val deleteBusiness: DeleteBusiness,
    private val syncUserProfile: SyncUserProfile,
    private val deleteUserBusinessData: DeleteUserBusinessData,
    private val recordClientVisit: RecordClientVisit,
    private val endBusinessDemo: EndBusinessDemo,
    private val seedDemoBusiness: SeedDemoBusiness,
    private val updateEmployeeDeparture: UpdateEmployeeDeparture,
) : EventHandler {
    override fun start(scope: CoroutineScope) {
        consumer
            .registerResultReceiver(AuthEvent.UserDeleted.TOPIC) { event: AuthEvent.UserDeleted ->
                deleteBusiness(event.userId).getOrThrow()
                deleteUserBusinessData(event.userId)
            }
            .registerResultReceiver(
                AuthEvent.AccountDeletionScheduled.TOPIC,
            ) { event: AuthEvent.AccountDeletionScheduled ->
                updateEmployeeDeparture(event.userId)
            }
            .registerResultReceiver(
                AuthEvent.AccountDeletionCancelled.TOPIC,
            ) { event: AuthEvent.AccountDeletionCancelled ->
                updateEmployeeDeparture(event.userId)
            }
            .registerResultReceiver(AuthEvent.DemoAccountCreated.TOPIC) { event: AuthEvent.DemoAccountCreated ->
                val demo = BusinessDemo(event.startedAt, event.expiresAt, event.businessKind)
                seedDemoBusiness(event.userId, event.timeZoneId, event.language, demo)
            }
            .registerResultReceiver(AuthEvent.DemoUpgraded.TOPIC) { event: AuthEvent.DemoUpgraded ->
                endBusinessDemo(event.userId)
            }
            .registerResultReceiver(UserEvent.Updated.TOPIC) { event: UserEvent.Updated ->
                syncUserProfile(
                    userId = event.userId,
                    name = event.name,
                    lastName = event.lastName,
                    email = event.email,
                    phone = event.phone,
                    telegramUsername = event.telegramUsername,
                    updatedAt = event.updatedAt,
                )
            }
            .registerResultReceiver(
                AppointmentEvent.ClientVisitBooked.TOPIC,
            ) { event: AppointmentEvent.ClientVisitBooked ->
                recordClientVisit(event.businessId, event.clientId, event.visitEnd)
            }
            .start(scope)
    }
}
