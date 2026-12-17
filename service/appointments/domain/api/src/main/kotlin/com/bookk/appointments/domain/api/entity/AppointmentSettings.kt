package com.bookk.appointments.domain.api.entity

import kotlinx.datetime.TimeZone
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
) {
    companion object {
        const val DEFAULT_MAX_PENDING_REQUESTS_PER_CLIENT = 10

        fun stub(businessId: Uuid = Uuid.random(), onlineBookingPaused: Boolean = false): AppointmentSettings {
            return AppointmentSettings(businessId = businessId, TimeZone.of("UTC"))
                .copy(onlineBookingPaused = onlineBookingPaused)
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
        when (violationOf(date, dateEnd, employeeSchedule)) {
            null -> Unit
            ScheduleViolation.BUSINESS_DATE -> throw BookingScheduleError.BusinessDateNotAllowed()
            ScheduleViolation.BUSINESS_TIME -> throw BookingScheduleError.BusinessTimeNotAllowed()
            ScheduleViolation.EMPLOYEE_DATE -> throw BookingScheduleError.EmployeeDateNotAllowed()
            ScheduleViolation.EMPLOYEE_TIME -> throw BookingScheduleError.EmployeeTimeNotAllowed()
        }
    }

    fun isBookable(date: Instant, dateEnd: Instant, employeeSchedule: Schedule?): Boolean {
        return violationOf(date, dateEnd, employeeSchedule) == null
    }

    fun bookingGap(): Duration {
        return inBetweenBreakInMinutes.minutes
    }

    private fun violationOf(date: Instant, dateEnd: Instant, employeeSchedule: Schedule?): ScheduleViolation? {
        if (!schedule.worksOn(date)) return ScheduleViolation.BUSINESS_DATE
        if (!schedule.covers(date, dateEnd, timeZone)) return ScheduleViolation.BUSINESS_TIME
        if (employeeSchedule == null) return null
        if (!employeeSchedule.worksOn(date)) return ScheduleViolation.EMPLOYEE_DATE
        if (!employeeSchedule.covers(date, dateEnd, timeZone)) return ScheduleViolation.EMPLOYEE_TIME
        return null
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
