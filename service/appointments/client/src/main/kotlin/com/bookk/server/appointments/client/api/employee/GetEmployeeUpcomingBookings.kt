package com.bookk.server.appointments.client.api.employee

import kotlin.uuid.Uuid

interface GetEmployeeUpcomingBookings {
    suspend operator fun invoke(businessId: Uuid, employeeId: Uuid): Result<EmployeeUpcomingBookings>
}
