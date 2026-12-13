package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.EmployeeDay
import com.bookk.appointments.domain.api.entity.ReminderCandidate
import com.bookk.appointments.domain.api.entity.ReminderKind
import com.bookk.appointments.domain.api.operation.SendReminders
import com.bookk.appointments.domain.datasource.AppointmentReminderDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SendRemindersImpl(
    private val reminderDataSource: AppointmentReminderDataSource,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : SendReminders {
    override suspend fun invoke(): Result<Unit> {
        val now = clock.now()
        val results = listOf(
            sendClientReminders(now),
            sendEmployeeReminders(now),
            sendDaySummaries(now),
        )
        return results.firstOrNull { it.isFailure } ?: Result.success(Unit)
    }

    private suspend fun sendClientReminders(now: Instant): Result<Unit> = inReadCommitted {
        ReminderKind.client.forEach { kind ->
            val candidates = reminderDataSource.getClientReminderCandidates(kind, kind.startsWithin(now))
            claimDue(kind, candidates).forEach { eventProducer.send(it.clientReminder()) }
        }
    }

    private suspend fun sendEmployeeReminders(now: Instant): Result<Unit> = inReadCommitted {
        val kind = ReminderKind.EMPLOYEE_BEFORE_APPOINTMENT
        val candidates = reminderDataSource.getEmployeeReminderCandidates(kind.startsWithin(now))
        claimDue(kind, candidates).forEach { eventProducer.send(it.employeeReminder()) }
    }

    private suspend fun claimDue(kind: ReminderKind, candidates: List<ReminderCandidate>): List<ReminderCandidate> {
        return candidates
            .filter { kind.isDue(it) }
            .sortedBy { it.appointmentId }
            .filter { reminderDataSource.claimReminder(it.appointmentId, kind, it.from) }
    }

    private suspend fun sendDaySummaries(now: Instant): Result<Unit> = inReadCommitted {
        val dayOffsEndingFrom = now.toLocalDateTime(TimeZone.UTC).date.minus(1, DateTimeUnit.DAY)
        reminderDataSource.getBusinessSchedules(dayOffsEndingFrom)
            .filter { it.isDaySummaryDue(now) }
            .groupBy({ it.timeZone }, { it.businessId })
            .flatMap { (timeZone, businessIds) -> tomorrowsDays(timeZone, businessIds, now) }
            .sortedWith(compareBy({ it.day.employeeUserId }, { it.day.businessId }))
            .filter { reminderDataSource.claimDaySummary(it.day.employeeUserId, it.day.businessId, it.date) }
            .forEach { eventProducer.send(it.summary()) }
    }

    private suspend fun tomorrowsDays(timeZone: TimeZone, businessIds: List<Uuid>, now: Instant): List<ZonedDay> {
        val localNow = now.toLocalDateTime(timeZone)
        val tomorrow = localNow.date.plus(1, DateTimeUnit.DAY)
        val dayAfter = tomorrow.plus(1, DateTimeUnit.DAY)
        val starts = tomorrow.atStartOfDayIn(timeZone)..<dayAfter.atStartOfDayIn(timeZone)
        return reminderDataSource.getEmployeeDays(businessIds, tomorrow, starts).map { day ->
            ZonedDay(day, timeZone, tomorrow)
        }
    }

    private suspend fun inReadCommitted(block: suspend () -> Unit): Result<Unit> {
        return transactionManager.transaction(TransactionIsolation.READ_COMMITTED, block)
    }

    private fun ReminderCandidate.clientReminder(): AppointmentEvent.Reminder {
        return AppointmentEvent.Reminder(
            clientUserId = recipientUserId,
            appointmentId = appointmentId,
            businessId = businessId,
            from = from,
            to = to,
            timeZone = timeZone,
            businessName = businessName,
            address = address,
            serviceNames = serviceNames,
        )
    }

    private fun ReminderCandidate.employeeReminder(): AppointmentEvent.EmployeeReminder {
        return AppointmentEvent.EmployeeReminder(
            employeeUserId = recipientUserId,
            appointmentId = appointmentId,
            businessId = businessId,
            from = from,
            to = to,
            timeZone = timeZone,
            businessName = businessName,
            serviceNames = serviceNames,
        )
    }

    private class ZonedDay(
        val day: EmployeeDay,
        val timeZone: TimeZone,
        val date: LocalDate,
    ) {
        fun summary(): AppointmentEvent.EmployeeDaySummary {
            return AppointmentEvent.EmployeeDaySummary(
                employeeUserId = day.employeeUserId,
                businessId = day.businessId,
                businessName = day.businessName,
                timeZone = timeZone,
                date = date,
                appointmentCount = day.appointmentCount,
                firstStart = day.firstStart,
            )
        }
    }
}
