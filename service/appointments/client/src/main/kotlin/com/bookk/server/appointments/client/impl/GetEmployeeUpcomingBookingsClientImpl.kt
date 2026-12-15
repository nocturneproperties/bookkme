package com.bookk.server.appointments.client.impl

import com.bookk.core.client.bodyOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.appointments.client.api.employee.EmployeeUpcomingBookings
import com.bookk.server.appointments.client.api.employee.GetEmployeeUpcomingBookings
import io.ktor.client.HttpClient
import io.ktor.client.plugins.resources.get
import kotlin.uuid.Uuid

internal class GetEmployeeUpcomingBookingsClientImpl(
    private val httpClient: HttpClient,
) : GetEmployeeUpcomingBookings {

    override suspend fun invoke(
        businessId: Uuid,
        employeeId: Uuid,
    ): Result<EmployeeUpcomingBookings> = runSuspendCatching {
        val resource = AppointmentsRouting.Api.Internal.EmployeeBookings(
            businessId = businessId,
            employeeId = employeeId,
        )
        httpClient.get(resource).bodyOrThrow()
    }
}
