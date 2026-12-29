package com.bookk.appointments.domain.impl.event

import com.bookk.appointments.domain.api.operation.DeleteBusinessAppointmentData
import com.bookk.appointments.domain.api.operation.DeleteClientAppointmentData
import com.bookk.appointments.domain.api.operation.DeleteUserAppointmentData
import com.bookk.appointments.domain.api.operation.SeedDemoAppointments
import com.bookk.appointments.domain.impl.operation.EndAppointmentsDemo
import com.bookk.appointments.domain.impl.operation.LinkClientUser
import com.bookk.appointments.domain.impl.operation.SyncEmployeePermission
import com.bookk.appointments.domain.impl.operation.UpdateBusinessInformation
import com.bookk.appointments.domain.impl.operation.UpdateClientContact
import com.bookk.appointments.domain.impl.operation.toClientContact
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.data.eventstreaming.registerResultReceiver
import com.bookk.server.auth.client.AuthEvent
import com.bookk.server.business.client.api.event.BusinessEvent
import kotlinx.coroutines.CoroutineScope

internal class AppointmentEventHandler(
    private val consumer: StandardEventConsumer,
    private val deleteBusinessAppointmentData: DeleteBusinessAppointmentData,
    private val updateBusinessInformation: UpdateBusinessInformation,
    private val deleteUserAppointmentData: DeleteUserAppointmentData,
    private val syncEmployeePermission: SyncEmployeePermission,
    private val linkClientUser: LinkClientUser,
    private val updateClientContact: UpdateClientContact,
    private val deleteClientAppointmentData: DeleteClientAppointmentData,
    private val seedDemoAppointments: SeedDemoAppointments,
    private val endAppointmentsDemo: EndAppointmentsDemo,
) : EventHandler {
    override fun start(scope: CoroutineScope) {
        consumer
            .registerResultReceiver(BusinessEvent.Deleted.TOPIC) { event: BusinessEvent.Deleted ->
                deleteBusinessAppointmentData(event.businessId)
            }
            .registerResultReceiver(BusinessEvent.Updated.TOPIC) { event: BusinessEvent.Updated ->
                updateBusinessInformation(event.business, event.updatedAt)
            }
            .registerResultReceiver(AuthEvent.UserDeleted.TOPIC) { event: AuthEvent.UserDeleted ->
                deleteUserAppointmentData(event.userId)
            }
            .registerResultReceiver(
                BusinessEvent.EmployeePermissionsChanged.TOPIC,
            ) { event: BusinessEvent.EmployeePermissionsChanged ->
                syncEmployeePermission(
                    event.employeeUserId,
                    event.businessId,
                    event.permissions.appointments,
                    event.suspended,
                    event.occurredAt,
                )
            }
            .registerResultReceiver(BusinessEvent.ClientLinked.TOPIC) { event: BusinessEvent.ClientLinked ->
                linkClientUser(
                    event.businessId,
                    event.clientId,
                    event.userId,
                    event.mergedClientIds,
                    event.details?.toClientContact(),
                )
            }
            .registerResultReceiver(BusinessEvent.ClientUpdated.TOPIC) { event: BusinessEvent.ClientUpdated ->
                updateClientContact(event.businessId, event.clientId, event.userId, event.details.toClientContact())
            }
            .registerResultReceiver(
                BusinessEvent.DemoBusinessSeeded.TOPIC,
            ) { event: BusinessEvent.DemoBusinessSeeded ->
                seedDemoAppointments(
                    businessId = event.businessId,
                    ownerUserId = event.ownerUserId,
                    employeeId = event.employeeId,
                    serviceIds = event.serviceIds,
                    clientIds = event.clientIds,
                )
            }
            .registerResultReceiver(BusinessEvent.ClientDeleted.TOPIC) { event: BusinessEvent.ClientDeleted ->
                deleteClientAppointmentData(event.businessId, event.clientId)
            }
            .registerResultReceiver(AuthEvent.DemoUpgraded.TOPIC) { event: AuthEvent.DemoUpgraded ->
                endAppointmentsDemo(event.userId)
            }
            .start(scope)
    }
}
