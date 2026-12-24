package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentRepresentation
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.TimeSlot
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class EmployeeBookings(
    private val appointmentDataSource: AppointmentDataSource,
) {
    suspend fun overlapping(businessId: Uuid, employeeId: Uuid, range: OpenEndRange<Instant>): List<BookedRange> {
        return appointmentDataSource.getEmployeeBookings(businessId, employeeId, range)
    }

    suspend fun requireFree(booking: AppointmentRepresentation, settings: AppointmentSettings) {
        val gap = settings.bookingGap()
        val conflicts = conflictsOf(booking, gap)
        if (conflicts.isNotEmpty()) throw BookingConflictError.EmployeeBusy(conflicts, gap)
    }

    private suspend fun conflictsOf(booking: AppointmentRepresentation, gap: Duration): List<TimeSlot> {
        val searched = booking.date - gap..<booking.dateEnd + gap
        return overlapping(booking.businessId, booking.employee.id, searched)
            .filter { it.id != booking.id }
            .sortedBy { it.start }
            .map { it.slot() }
    }
}
