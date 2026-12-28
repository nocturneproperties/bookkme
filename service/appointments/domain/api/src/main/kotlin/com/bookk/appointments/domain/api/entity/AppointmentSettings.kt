package com.bookk.appointments.domain.api.entity

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import library.permissions.ResourcePermission
import library.schedule.Schedule
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class AppointmentSettings(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val businessId: Uuid,
    @ProtoNumber(3) val timeZone: TimeZone,
    @ProtoNumber(4) val schedule: Schedule,
    @ProtoNumber(5) val automaticApproval: Boolean,
    @ProtoNumber(6) val inBetweenBreakInMinutes: Int,
    @ProtoNumber(7) val appointmentNote: String,
    @ProtoNumber(8) val permissions: ResourcePermission,
    @ProtoNumber(9) val automaticCompletion: Boolean,
    @ProtoNumber(10) val maxPendingRequestsPerClient: Int = DEFAULT_MAX_PENDING_REQUESTS_PER_CLIENT,
    @ProtoNumber(11) val clientReminders: ClientReminders = ClientReminders.DEFAULT,
    @ProtoNumber(12) val onlineBookingPaused: Boolean = false,
    @ProtoNumber(13) val maxBookingDaysAhead: Int = MAX_BOOKING_DAYS_AHEAD,
    @ProtoNumber(14) val minBookingNoticeMinutes: Int = NO_BOOKING_NOTICE_MINUTES,
) {
    companion object {
        const val DEFAULT_MAX_PENDING_REQUESTS_PER_CLIENT = 10
        const val MIN_BOOKING_DAYS_AHEAD = 1
        const val MAX_BOOKING_DAYS_AHEAD = 730
        const val NO_BOOKING_NOTICE_MINUTES = 0
        const val MAX_BOOKING_NOTICE_MINUTES = 10_080

        fun stub(
            businessId: Uuid = Uuid.random(),
            onlineBookingPaused: Boolean = false,
            maxBookingDaysAhead: Int = MAX_BOOKING_DAYS_AHEAD,
            minBookingNoticeMinutes: Int = NO_BOOKING_NOTICE_MINUTES,
        ): AppointmentSettings {
            return AppointmentSettings(businessId = businessId, TimeZone.of("UTC")).copy(
                onlineBookingPaused = onlineBookingPaused,
                maxBookingDaysAhead = maxBookingDaysAhead,
                minBookingNoticeMinutes = minBookingNoticeMinutes,
            )
        }
    }

    constructor(businessId: Uuid, timeZone: TimeZone) : this(
        id = Uuid.random(),
        businessId = businessId,
        timeZone = timeZone,
        schedule = Schedule(),
        automaticApproval = false,
        inBetweenBreakInMinutes = 10,
        appointmentNote = "",
        permissions = ResourcePermission.NONE,
        automaticCompletion = true,
        clientReminders = ClientReminders.DEFAULT,
    )

    fun requireBookable(date: Instant, dateEnd: Instant, employeeSchedule: Schedule?) {
        val violation = violationOf(date, dateEnd, employeeSchedule) ?: return
        val day = date.toLocalDateTime(timeZone).date
        throw rejectionFor(violation, day, employeeSchedule ?: Schedule.empty())
    }

    fun isBookable(date: Instant, dateEnd: Instant, employeeSchedule: Schedule?): Boolean {
        return violationOf(date, dateEnd, employeeSchedule) == null
    }

    fun bookingGap(): Duration {
        return inBetweenBreakInMinutes.minutes
    }

    fun isWithinBookingWindow(start: Instant, now: Instant): Boolean {
        return isWithinBookingWindow(start.toLocalDateTime(timeZone).date, now)
    }

    fun isWithinBookingWindow(date: LocalDate, now: Instant): Boolean {
        val today = now.toLocalDateTime(timeZone).date
        return date <= today.plus(DatePeriod(days = maxBookingDaysAhead))
    }

    fun isWithinBookingNotice(start: Instant, now: Instant): Boolean {
        return start in now..<earliestBookableStart(now)
    }

    fun earliestBookableStart(now: Instant): Instant {
        return now + minBookingNoticeMinutes.minutes
    }

    private fun violationOf(date: Instant, dateEnd: Instant, employeeSchedule: Schedule?): ScheduleViolation? {
        if (!schedule.worksOn(date)) return ScheduleViolation.BUSINESS_DATE
        if (!schedule.covers(date, dateEnd, timeZone)) return ScheduleViolation.BUSINESS_TIME
        if (employeeSchedule == null) return null
        if (!employeeSchedule.worksOn(date)) return ScheduleViolation.EMPLOYEE_DATE
        if (!employeeSchedule.covers(date, dateEnd, timeZone)) return ScheduleViolation.EMPLOYEE_TIME
        return null
    }

    private fun rejectionFor(violation: ScheduleViolation, day: LocalDate, employee: Schedule): BookingScheduleError {
        return when (violation) {
            ScheduleViolation.BUSINESS_DATE -> BookingScheduleError.BusinessDateNotAllowed()
            ScheduleViolation.BUSINESS_TIME -> BookingScheduleError.BusinessTimeNotAllowed(schedule.workingTimeOn(day))
            ScheduleViolation.EMPLOYEE_DATE -> BookingScheduleError.EmployeeDateNotAllowed()
            ScheduleViolation.EMPLOYEE_TIME -> BookingScheduleError.EmployeeTimeNotAllowed(employee.workingTimeOn(day))
        }
    }

    private fun Schedule.worksOn(date: Instant): Boolean {
        return isWorkday(date.toLocalDateTime(timeZone).date) || isWorkingAt(date, timeZone)
    }
}

private enum class ScheduleViolation {
    BUSINESS_DATE,
    BUSINESS_TIME,
    EMPLOYEE_DATE,
    EMPLOYEE_TIME,
}
