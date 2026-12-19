package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.BookingConflictError
import com.bookk.appointments.domain.api.entity.BookingScheduleError
import com.bookk.appointments.domain.api.entity.BookingServerError
import com.bookk.appointments.domain.api.entity.TimeSlot
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import kotlinx.datetime.LocalTime
import library.schedule.WorkHour
import org.junit.jupiter.api.Assertions.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal object BookingErrorFixtures {
    private const val BREAK_MINUTES = 15

    private val conflicts = listOf(
        TimeSlot(Instant.parse("2030-06-03T14:00:00Z"), Instant.parse("2030-06-03T15:00:00Z")),
        TimeSlot(Instant.parse("2030-06-03T16:10:00Z"), Instant.parse("2030-06-03T17:00:00Z")),
    )

    private val workingHours = listOf(
        WorkHour(LocalTime(9, 0), LocalTime(12, 0)),
        WorkHour(LocalTime(13, 0), LocalTime(17, 0)),
    )

    fun employeeBusy(): BookingConflictError.EmployeeBusy {
        return BookingConflictError.EmployeeBusy(conflicts, BREAK_MINUTES.minutes)
    }

    fun businessTimeNotAllowed(): BookingScheduleError.BusinessTimeNotAllowed {
        return BookingScheduleError.BusinessTimeNotAllowed(workingHours)
    }

    fun employeeTimeNotAllowed(): BookingScheduleError.EmployeeTimeNotAllowed {
        return BookingScheduleError.EmployeeTimeNotAllowed(workingHours)
    }

    suspend fun HttpResponse.assertBusyWithConflicts() {
        assertEquals(HttpStatusCode.UnprocessableEntity, status)
        val error = body<BookingServerError>()
        assertEquals(AppointmentErrorCodes.EMPLOYEE_BUSY, error.errorCode)
        assertEquals(conflicts, error.conflicts)
        assertEquals(BREAK_MINUTES, error.breakMinutes)
        assertEquals(emptyList<WorkHour>(), error.workingHours)
    }

    suspend fun HttpResponse.assertOutsideWorkingHours(errorCode: Int) {
        assertEquals(HttpStatusCode.UnprocessableEntity, status)
        val error = body<BookingServerError>()
        assertEquals(errorCode, error.errorCode)
        assertEquals(workingHours, error.workingHours)
        assertEquals(emptyList<TimeSlot>(), error.conflicts)
        assertEquals(null, error.breakMinutes)
    }
}
