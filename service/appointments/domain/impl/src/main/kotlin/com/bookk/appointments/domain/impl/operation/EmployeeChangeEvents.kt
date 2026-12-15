package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.library.serializer.moneyFormatter
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.appointments.client.api.event.ReassignmentRole
import kotlin.uuid.Uuid

internal class EmployeeChangeEvents(
    private val eventProducer: StandardEventProducer,
) {
    suspend fun appointmentMoved(
        actorId: Uuid,
        previous: Appointment,
        moved: Appointment,
        business: BusinessSnapshot,
    ) {
        reassignmentRecipients(actorId, previous, moved).forEach { (role, recipientUserId) ->
            eventProducer.send(reassigned(recipientUserId, role, moved, business))
        }
    }

    suspend fun requestEdited(
        actorId: Uuid,
        previous: AppointmentRequest,
        edited: AppointmentRequest,
        business: BusinessSnapshot,
    ) {
        if (edited.employee.id != previous.employee.id) moveRequestPushes(actorId, previous, edited, business)
        if (tellsClient(actorId, previous, edited)) eventProducer.send(requestUpdated(previous, edited, business))
    }

    private fun reassignmentRecipients(
        actorId: Uuid,
        previous: Appointment,
        moved: Appointment,
    ): List<Pair<ReassignmentRole, Uuid>> {
        val previousEmployee = previous.employee.takeUnless { it.erased }
        val concerned = listOf(
            ReassignmentRole.CLIENT to moved.client.userId,
            ReassignmentRole.EMPLOYEE to moved.employee.userId,
            ReassignmentRole.PREVIOUS_EMPLOYEE to previousEmployee?.userId,
        )
        return concerned.mapNotNull { (role, userId) -> userId?.takeIf { it != actorId }?.let { role to it } }
    }

    private fun reassigned(
        recipientUserId: Uuid,
        role: ReassignmentRole,
        appointment: Appointment,
        business: BusinessSnapshot,
    ): AppointmentEvent.Reassigned {
        return AppointmentEvent.Reassigned(
            recipientUserId = recipientUserId,
            role = role,
            appointmentId = appointment.id,
            businessId = appointment.businessId,
            from = appointment.date,
            to = appointment.dateEnd,
            timeZone = business.timeZone,
            businessName = business.name,
            serviceNames = appointment.services.map { it.name },
        )
    }

    private suspend fun moveRequestPushes(
        actorId: Uuid,
        previous: AppointmentRequest,
        edited: AppointmentRequest,
        business: BusinessSnapshot,
    ) {
        if (!previous.employee.erased) {
            eventProducer.send(AppointmentEvent.RequestResolved(previous.id, previous.employee.userId))
        }
        if (edited.employee.userId != actorId) eventProducer.send(requestCreated(edited, business))
    }

    private fun requestCreated(
        request: AppointmentRequest,
        business: BusinessSnapshot,
    ): AppointmentEvent.RequestCreated {
        return AppointmentEvent.RequestCreated(
            clientUserId = request.client.userId,
            employeeUserId = request.employee.userId,
            from = request.date,
            to = request.dateEnd,
            timeZone = business.timeZone,
            price = moneyFormatter.print(request.totalAmount),
            requestId = request.id,
            businessId = request.businessId,
            serviceNames = request.services.map { it.name },
        )
    }

    private fun tellsClient(actorId: Uuid, previous: AppointmentRequest, edited: AppointmentRequest): Boolean {
        val movesEmployee = edited.employee.id != previous.employee.id
        val changesBooking = movesEmployee || edited.date != previous.date || edited.hasOtherServicesThan(previous)
        return changesBooking && edited.client.userId != actorId
    }

    private fun requestUpdated(
        previous: AppointmentRequest,
        edited: AppointmentRequest,
        business: BusinessSnapshot,
    ): AppointmentEvent.RequestUpdated {
        return AppointmentEvent.RequestUpdated(
            clientUserId = edited.client.userId,
            requestId = edited.id,
            businessId = edited.businessId,
            from = edited.date,
            to = edited.dateEnd,
            timeZone = business.timeZone,
            businessName = business.name,
            serviceNames = edited.services.map { it.name },
            previousFrom = previous.date,
            servicesChanged = edited.hasOtherServicesThan(previous),
            employeeChanged = edited.employee.id != previous.employee.id,
        )
    }
}
