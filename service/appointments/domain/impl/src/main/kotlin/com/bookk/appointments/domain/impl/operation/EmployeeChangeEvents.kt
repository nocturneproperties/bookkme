package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.library.serializer.moneyFormatter
import com.bookk.server.appointments.client.api.event.AppointmentEvent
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
        val told = ReassignmentRecipients.of(actorId, previous, moved)
        if (told.isEmpty()) return
        eventProducer.send(reassigned(told, moved, business))
    }

    suspend fun requestEdited(
        actorId: Uuid,
        previous: AppointmentRequest,
        edited: AppointmentRequest,
        business: BusinessSnapshot,
    ) {
        if (edited.employee.id != previous.employee.id) moveRequestPushes(actorId, previous, edited, business)
        if (edited.client.userId != actorId) eventProducer.send(requestUpdated(edited, business))
    }

    private fun reassigned(
        told: ReassignmentRecipients,
        appointment: Appointment,
        business: BusinessSnapshot,
    ): AppointmentEvent.Reassigned {
        return AppointmentEvent.Reassigned(
            clientUserId = told.clientUserId,
            employeeUserId = told.employeeUserId,
            previousEmployeeUserId = told.previousEmployeeUserId,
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

    private fun requestUpdated(
        request: AppointmentRequest,
        business: BusinessSnapshot,
    ): AppointmentEvent.RequestUpdated {
        return AppointmentEvent.RequestUpdated(
            clientUserId = request.client.userId,
            requestId = request.id,
            businessId = request.businessId,
            from = request.date,
            to = request.dateEnd,
            timeZone = business.timeZone,
            businessName = business.name,
            serviceNames = request.services.map { it.name },
        )
    }

    private class ReassignmentRecipients(
        val clientUserId: Uuid?,
        val employeeUserId: Uuid?,
        val previousEmployeeUserId: Uuid?,
    ) {
        fun isEmpty(): Boolean {
            return clientUserId == null && employeeUserId == null && previousEmployeeUserId == null
        }

        companion object {
            fun of(actorId: Uuid, previous: Appointment, appointment: Appointment): ReassignmentRecipients {
                val previousEmployee = previous.employee.takeUnless { it.erased }
                return ReassignmentRecipients(
                    clientUserId = appointment.client.userId?.takeIf { it != actorId },
                    employeeUserId = appointment.employee.userId.takeIf { it != actorId },
                    previousEmployeeUserId = previousEmployee?.userId?.takeIf { it != actorId },
                )
            }
        }
    }
}
