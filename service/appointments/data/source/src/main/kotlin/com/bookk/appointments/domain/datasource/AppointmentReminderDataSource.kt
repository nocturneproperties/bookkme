package com.bookk.appointments.domain.datasource

import com.bookk.appointments.domain.api.entity.BusinessSchedule
import com.bookk.appointments.domain.api.entity.EmployeeDay
import com.bookk.appointments.domain.api.entity.ReminderCandidate
import com.bookk.appointments.domain.api.entity.ReminderKind
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface AppointmentReminderDataSource {
    suspend fun getClientReminderCandidates(
        kind: ReminderKind,
        startingIn: ClosedRange<Instant>,
    ): List<ReminderCandidate>
    suspend fun getEmployeeReminderCandidates(startingIn: ClosedRange<Instant>): List<ReminderCandidate>
    suspend fun getBusinessSchedules(datesFrom: LocalDate, notSummarizedAt: Instant): List<BusinessSchedule>
    suspend fun getEmployeeDays(
        businessIds: Collection<Uuid>,
        day: LocalDate,
        startingIn: OpenEndRange<Instant>,
    ): List<EmployeeDay>
    suspend fun claimReminder(appointmentId: Uuid, kind: ReminderKind, startsAt: Instant): Boolean
    suspend fun claimDaySummary(employeeUserId: Uuid, businessId: Uuid, day: LocalDate): Boolean
    suspend fun markDaySummarized(businessIds: Collection<Uuid>, day: LocalDate, dayStartsAt: Instant)
    suspend fun deleteSentBefore(cutoff: Instant)
}
