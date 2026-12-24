package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.appointments.client.api.employee.EmployeeUpcomingBookings
import com.bookk.server.appointments.client.api.employee.GetEmployeeUpcomingBookings
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class GetEmployeeUpcomingBookingsImpl(
    private val appointmentDataSource: AppointmentDataSource,
    private val requestDataSource: AppointmentRequestDataSource,
    private val transactionManager: TransactionManager,
) : GetEmployeeUpcomingBookings {

    override suspend fun invoke(
        businessId: Uuid,
        employeeId: Uuid,
    ): Result<EmployeeUpcomingBookings> = transactionManager.transaction {
        val now = Clock.System.now()
        EmployeeUpcomingBookings(
            appointments = appointmentDataSource.countUpcomingOfEmployee(businessId, employeeId, now),
            requests = requestDataSource.countPendingOfEmployee(businessId, employeeId, now),
        )
    }
}
