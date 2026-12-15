package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.RequestClientSnapshot
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.business.domain.api.appointment.entity.AppointmentBookingContext
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.service.entity.Service
import kotlin.uuid.Uuid

internal fun AppointmentBookingContext.employeeSnapshot() = EmployeeSnapshot(
    id = employee.id,
    userId = employee.userId,
    fullName = "${employee.name} ${employee.lastName}".trim(),
)

internal fun AppointmentBookingContext.clientSnapshot(): ClientSnapshot {
    return ClientSnapshot(
        id = client.id,
        fullName = clientFullName(client.name, client.lastName),
        phone = client.phone,
        email = client.email,
        userId = client.userId,
        detailsUpdatedAt = clientDetailsUpdatedAt,
    )
}

internal fun AppointmentBookingContext.requestClientSnapshot(requestingUserId: Uuid): RequestClientSnapshot {
    return RequestClientSnapshot(
        id = client.id,
        fullName = clientFullName(client.name, client.lastName),
        phone = client.phone,
        email = client.email,
        userId = requestingUserId,
        detailsUpdatedAt = clientDetailsUpdatedAt,
    )
}

internal fun AppointmentBookingContext.serviceSnapshots(requested: List<RequestedService>): List<ServiceSnapshot> {
    val servicesById = services.associateBy { it.id }
    return requested
        .flatMap { service -> List(service.count) { servicesById.getValue(service.serviceId) } }
        .map {
            ServiceSnapshot(
                id = it.id,
                name = it.name,
                groupId = it.group.id,
                groupName = it.group.name,
                price = it.price,
                duration = it.duration,
            )
        }
}

internal fun Employee.toSnapshot(): EmployeeSnapshot {
    return EmployeeSnapshot(id = id, userId = userId, fullName = "$name $lastName".trim())
}

internal fun Service.toSnapshot(): ServiceSnapshot {
    return ServiceSnapshot(
        id = id,
        name = name,
        groupId = group.id,
        groupName = group.name,
        price = price,
        duration = duration,
    )
}
