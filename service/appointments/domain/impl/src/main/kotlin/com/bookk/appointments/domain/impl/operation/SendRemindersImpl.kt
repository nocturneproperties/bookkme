package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.BusinessSchedule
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

    private suspend fun sendDaySummaries(now: Instant): Result<Unit> {
        val dueBusinesses = inReadCommitted { dueBusinesses(now) }.getOrElse { return Result.failure(it) }

        val results = dueBusinesses
            .chunked(DAY_SUMMARY_BATCH)
            .map { batch ->
                inReadCommitted { summarize(batch, now) }
            }
        return results.firstOrNull { it.isFailure } ?: Result.success(Unit)
    }

    private suspend fun dueBusinesses(now: Instant): List<BusinessSchedule> {
        val scheduleDatesFrom = now.toLocalDateTime(TimeZone.UTC).date.minus(1, DateTimeUnit.DAY)
        return reminderDataSource.getBusinessSchedules(scheduleDatesFrom, now)
            .filter { it.isDaySummaryDue(now) }
            .sortedBy { it.businessId }
    }

    private suspend fun summarize(businesses: List<BusinessSchedule>, now: Instant) {
        val tomorrows = businesses
            .groupBy({ it.timeZone }, { it.businessId })
            .map { (timeZone, businessIds) -> Tomorrow(timeZone, businessIds, now) }
        tomorrows
            .flatMap { tomorrowsDays(it) }
            .sortedWith(compareBy({ it.day.employeeUserId }, { it.day.businessId }))
            .filter { reminderDataSource.claimDaySummary(it.day.employeeUserId, it.day.businessId, it.date) }
            .forEach { eventProducer.send(it.summary()) }
        tomorrows
            .forEach { reminderDataSource.markDaySummarized(it.businessIds, it.date, it.starts.start) }
    }

    private suspend fun tomorrowsDays(tomorrow: Tomorrow): List<ZonedDay> {
        val days = reminderDataSource.getEmployeeDays(tomorrow.businessIds, tomorrow.date, tomorrow.starts)
        return days.map { ZonedDay(it, tomorrow.timeZone, tomorrow.date) }
    }

    private suspend fun <T> inReadCommitted(block: suspend () -> T): Result<T> {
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

    private class Tomorrow(val timeZone: TimeZone, val businessIds: List<Uuid>, now: Instant) {
        val date: LocalDate = now.toLocalDateTime(timeZone).date.plus(1, DateTimeUnit.DAY)
        private val dayAfter: LocalDate = date.plus(1, DateTimeUnit.DAY)
        val starts: OpenEndRange<Instant> = date.atStartOfDayIn(timeZone)..<dayAfter.atStartOfDayIn(timeZone)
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

    private companion object {
        const val DAY_SUMMARY_BATCH = 100
    }
}
