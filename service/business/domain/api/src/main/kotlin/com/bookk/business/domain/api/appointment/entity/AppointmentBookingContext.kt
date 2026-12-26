package com.bookk.business.domain.api.appointment.entity

import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.client.entity.toRemote
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.service.entity.Service
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

@Serializable
data class AppointmentBookingContext(
    @ProtoNumber(1) val employee: Employee,
    @ProtoNumber(2) val client: ClientRemote,
    @ProtoNumber(3) val services: List<Service>,
    @ProtoNumber(4) val clientDetailsUpdatedAt: Instant,
) {
    companion object {
        fun of(employee: Employee, client: Client, services: List<Service>): AppointmentBookingContext {
            return AppointmentBookingContext(employee, client.toRemote(), services, client.requireDetailsUpdatedAt())
        }

        fun stub(
            employee: Employee = Employee.stub(),
            client: ClientRemote = ClientRemote.stub(),
            services: List<Service> = listOf(Service.stub(businessId = employee.businessId)),
            clientDetailsUpdatedAt: Instant = Instant.fromEpochMilliseconds(0),
        ) = AppointmentBookingContext(
            employee = employee,
            client = client,
            services = services,
            clientDetailsUpdatedAt = clientDetailsUpdatedAt,
        )
    }
}
