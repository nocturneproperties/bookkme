package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentRepresentation
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.BookingConflictError
import library.schedule.Schedule

internal class EmployeeTimetable(
    private val settings: AppointmentSettings,
    private val schedule: Schedule,
    bookings: List<BookedRange>,
) {
    private val bookings = bookings.toMutableList()
    private val gap = settings.bookingGap()

    fun requireFits(booking: AppointmentRepresentation) {
        settings.requireBookable(booking.date, booking.dateEnd, schedule)
        if (isBusyAt(booking)) throw BookingConflictError.EmployeeBusy()
    }

    fun add(booking: AppointmentRepresentation) {
        bookings += BookedRange(booking.id, booking.date, booking.dateEnd)
    }

    private fun isBusyAt(booking: AppointmentRepresentation): Boolean {
        return bookings.any { it.id != booking.id && it.blocks(booking.date, booking.dateEnd, gap) }
    }
}
