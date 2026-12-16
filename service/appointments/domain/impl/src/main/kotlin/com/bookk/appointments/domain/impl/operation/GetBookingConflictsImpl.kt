package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.BookingConflict
import com.bookk.appointments.domain.api.entity.BookingConflictPage
import com.bookk.appointments.domain.api.operation.GetBookingConflicts
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.PageRequest
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.uuid.Uuid

internal class GetBookingConflictsImpl(
    private val requestDataSource: AppointmentRequestDataSource,
    private val appointmentDataSource: AppointmentDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val settingsDataSource: AppointmentSettingsDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : GetBookingConflicts {
    override suspend fun invoke(
        userId: Uuid,
        businessId: Uuid,
        employeeId: Uuid?,
        limit: Int?,
        cursor: String?,
    ): Result<BookingConflictPage> {
        val page = PageRequest.of(limit, cursor).getOrElse { return Result.failure(it) }

        return transactionManager.transaction {
            appointmentPermissionDataSource.getPermission(userId, businessId).assert(PermissionAction.VIEW)
            val gap = settingsDataSource.get(businessId)?.bookingGap() ?: throw Error.NotFound()

            val requests = requestDataSource.getBlockedPage(businessId, employeeId, clock.now(), gap, page)
            val appointments = appointmentDataSource.getBlocking(businessId, requests.items, gap)
            BookingConflictPage.of(requests.map { conflictOf(it, appointments, gap) })
        }
    }

    private fun conflictOf(
        request: AppointmentRequest,
        appointments: List<Appointment>,
        gap: Duration,
    ): BookingConflict {
        return BookingConflict(request, appointments.filter { request.isBlockedBy(it, gap) })
    }
}
