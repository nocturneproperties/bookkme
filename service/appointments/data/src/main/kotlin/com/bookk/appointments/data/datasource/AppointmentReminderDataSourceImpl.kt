package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentPermissionGrantsTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.BusinessDaySummaryDoneTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.ReminderOffsetBits
import com.bookk.appointments.data.orm.table.SentDaySummaryTable
import com.bookk.appointments.data.orm.table.SentReminderTable
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.BusinessSchedule
import com.bookk.appointments.domain.api.entity.EmployeeDay
import com.bookk.appointments.domain.api.entity.ReminderCandidate
import com.bookk.appointments.domain.api.entity.ReminderKind
import com.bookk.appointments.domain.datasource.AppointmentReminderDataSource
import com.bookk.core.data.DataSource
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import library.schedule.DayOffRange
import library.schedule.ExtraWorkDay
import library.schedule.Schedule
import library.schedule.WorkHour
import library.schedule.toWorkingDays
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.between
import org.jetbrains.exposed.v1.core.count
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.min
import org.jetbrains.exposed.v1.core.notExists
import org.jetbrains.exposed.v1.jdbc.Query
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import kotlin.experimental.and
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentReminderDataSourceImpl : DataSource(), AppointmentReminderDataSource {

    override suspend fun getClientReminderCandidates(
        kind: ReminderKind,
        startingIn: ClosedRange<Instant>,
    ): List<ReminderCandidate> = dbQuery {
        val offset = requireNotNull(kind.clientOffset) { "$kind is not a client reminder" }
        val clientUserId = AppointmentTable.clientUserId
        val query = AppointmentTable
            .join(AppointmentBusinessTable, JoinType.INNER, AppointmentTable.businessId, AppointmentBusinessTable.id)
            .join(SettingsTable, JoinType.INNER, AppointmentTable.businessId, SettingsTable.businessId)
            .select(candidateColumns + clientUserId)
            .where {
                scheduledStartingIn(startingIn) and
                    clientUserId.isNotNull() and
                    (SettingsTable.clientReminders inList bitsWith(ReminderOffsetBits.bit(offset))) and
                    notClaimed(kind)
            }
        candidates(query) { requireNotNull(it[clientUserId]) }
    }

    override suspend fun getEmployeeReminderCandidates(startingIn: ClosedRange<Instant>): List<ReminderCandidate> =
        dbQuery {
            val employeeUserId = AppointmentTable.employeeUserId
            val query = AppointmentTable
                .join(
                    AppointmentBusinessTable,
                    JoinType.INNER,
                    AppointmentTable.businessId,
                    AppointmentBusinessTable.id,
                )
                .select(candidateColumns + employeeUserId)
                .where {
                    scheduledStartingIn(startingIn) and
                        employeeNotSuspended() and
                        AppointmentTable.employeeRemovedAt.isNull() and
                        notClaimed(ReminderKind.EMPLOYEE_BEFORE_APPOINTMENT)
                }
            candidates(query) { it[employeeUserId] }
        }

    override suspend fun getBusinessSchedules(
        datesFrom: LocalDate,
        notSummarizedAt: Instant,
    ): List<BusinessSchedule> = dbQuery {
        val workingHours = workingHoursByBusiness(notSummarizedAt)
        val dayOffs = dayOffsByBusiness(datesFrom, notSummarizedAt)
        val extraWorkDays = extraWorkDaysByBusiness(datesFrom, notSummarizedAt)
        AppointmentBusinessTable
            .select(
                AppointmentBusinessTable.id,
                AppointmentBusinessTable.timeZone,
                AppointmentBusinessTable.workingDays,
            )
            .where { businessNotSummarized(AppointmentBusinessTable.id, notSummarizedAt) }
            .map { row ->
                val businessId = row[AppointmentBusinessTable.id].value
                val schedule = Schedule(
                    workingDays = row[AppointmentBusinessTable.workingDays].toWorkingDays(),
                    workingHours = workingHours[businessId].orEmpty(),
                    dayOffs = dayOffs[businessId].orEmpty(),
                    extraWorkDays = extraWorkDays[businessId].orEmpty(),
                )
                BusinessSchedule(businessId, TimeZone.of(row[AppointmentBusinessTable.timeZone]), schedule)
            }
    }

    override suspend fun getEmployeeDays(
        businessIds: Collection<Uuid>,
        day: LocalDate,
        startingIn: OpenEndRange<Instant>,
    ): List<EmployeeDay> = dbQuery {
        if (businessIds.isEmpty()) return@dbQuery emptyList()
        val appointmentCount = AppointmentTable.id.count()
        val firstStart = AppointmentTable.dateStart.min()
        AppointmentTable
            .join(AppointmentBusinessTable, JoinType.INNER, AppointmentTable.businessId, AppointmentBusinessTable.id)
            .select(
                AppointmentTable.employeeUserId,
                AppointmentTable.businessId,
                AppointmentBusinessTable.name,
                appointmentCount,
                firstStart,
            )
            .where {
                (AppointmentTable.businessId inList businessIds) and
                    (AppointmentTable.status eq AppointmentStatus.SCHEDULED) and
                    (AppointmentTable.dateStart greaterEq startingIn.start) and
                    (AppointmentTable.dateStart less startingIn.endExclusive) and
                    employeeNotSuspended() and
                    AppointmentTable.employeeRemovedAt.isNull() and
                    notSummarized(day)
            }
            .groupBy(AppointmentTable.employeeUserId, AppointmentTable.businessId, AppointmentBusinessTable.name)
            .map {
                EmployeeDay(
                    employeeUserId = it[AppointmentTable.employeeUserId],
                    businessId = it[AppointmentTable.businessId].value,
                    businessName = it[AppointmentBusinessTable.name],
                    appointmentCount = it[appointmentCount].toInt(),
                    firstStart = requireNotNull(it[firstStart]),
                )
            }
    }

    override suspend fun claimReminder(appointmentId: Uuid, kind: ReminderKind, startsAt: Instant): Boolean = dbQuery {
        val inserted = SentReminderTable.insertIgnore {
            it[this.appointmentId] = appointmentId
            it[this.kind] = kind
            it[this.startsAt] = startsAt
        }
        inserted.insertedCount == 1
    }

    override suspend fun claimDaySummary(employeeUserId: Uuid, businessId: Uuid, day: LocalDate): Boolean = dbQuery {
        val inserted = SentDaySummaryTable.insertIgnore {
            it[this.employeeUserId] = employeeUserId
            it[this.businessId] = businessId
            it[this.day] = day
        }
        inserted.insertedCount == 1
    }

    override suspend fun markDaySummarized(
        businessIds: Collection<Uuid>,
        day: LocalDate,
        dayStartsAt: Instant,
    ) = dbQuery<Unit> {
        if (businessIds.isEmpty()) return@dbQuery

        BusinessDaySummaryDoneTable.batchInsert(businessIds, ignore = true, shouldReturnGeneratedValues = false) {
            this[BusinessDaySummaryDoneTable.businessId] = it
            this[BusinessDaySummaryDoneTable.day] = day
            this[BusinessDaySummaryDoneTable.dayStartsAt] = dayStartsAt
        }
    }

    override suspend fun deleteSentBefore(cutoff: Instant) = dbQuery<Unit> {
        val cutoffDay = cutoff.toLocalDateTime(TimeZone.UTC).date
        SentReminderTable.deleteWhere { SentReminderTable.startsAt less cutoff }
        SentDaySummaryTable.deleteWhere { SentDaySummaryTable.day less cutoffDay }
        BusinessDaySummaryDoneTable.deleteWhere { BusinessDaySummaryDoneTable.day less cutoffDay }
    }

    private fun workingHoursByBusiness(notSummarizedAt: Instant): Map<Uuid, Map<DayOfWeek, List<WorkHour>>> {
        return WorkingHoursTable
            .select(
                WorkingHoursTable.businessId,
                WorkingHoursTable.dayOfWeek,
                WorkingHoursTable.startTime,
                WorkingHoursTable.endTime,
            )
            .where { businessNotSummarized(WorkingHoursTable.businessId, notSummarizedAt) }
            .groupBy { it[WorkingHoursTable.businessId].value }
            .mapValues { (_, rows) ->
                rows.groupBy(
                    { DayOfWeek(it[WorkingHoursTable.dayOfWeek].toInt()) },
                    { WorkHour(from = it[WorkingHoursTable.startTime], to = it[WorkingHoursTable.endTime]) },
                )
            }
    }

    private fun dayOffsByBusiness(endingFrom: LocalDate, notSummarizedAt: Instant): Map<Uuid, List<DayOffRange>> {
        return DayOffsTable
            .select(DayOffsTable.businessId, DayOffsTable.startDate, DayOffsTable.endDate)
            .where {
                (DayOffsTable.endDate greaterEq endingFrom) and
                    businessNotSummarized(DayOffsTable.businessId, notSummarizedAt)
            }
            .groupBy(
                { it[DayOffsTable.businessId].value },
                { DayOffRange(start = it[DayOffsTable.startDate], end = it[DayOffsTable.endDate]) },
            )
    }

    private fun extraWorkDaysByBusiness(from: LocalDate, notSummarizedAt: Instant): Map<Uuid, List<ExtraWorkDay>> {
        return ExtraWorkDaysTable
            .select(
                ExtraWorkDaysTable.businessId,
                ExtraWorkDaysTable.date,
                ExtraWorkDaysTable.startTime,
                ExtraWorkDaysTable.endTime,
            )
            .where {
                (ExtraWorkDaysTable.date greaterEq from) and
                    businessNotSummarized(ExtraWorkDaysTable.businessId, notSummarizedAt)
            }
            .groupBy { it[ExtraWorkDaysTable.businessId].value }
            .mapValues { (_, rows) -> rows.toExtraWorkDays() }
    }

    private fun List<ResultRow>.toExtraWorkDays(): List<ExtraWorkDay> {
        return groupBy(
            { it[ExtraWorkDaysTable.date] },
            { WorkHour(from = it[ExtraWorkDaysTable.startTime], to = it[ExtraWorkDaysTable.endTime]) },
        ).map { (date, hours) -> ExtraWorkDay(date, hours) }
    }

    private fun businessNotSummarized(businessId: Column<EntityID<Uuid>>, at: Instant): Op<Boolean> {
        val summarized = BusinessDaySummaryDoneTable
            .select(BusinessDaySummaryDoneTable.businessId)
            .where {
                (BusinessDaySummaryDoneTable.businessId eq businessId) and
                    (BusinessDaySummaryDoneTable.dayStartsAt greater at)
            }
        return notExists(summarized)
    }

    private val candidateColumns: List<Column<*>> = listOf(
        AppointmentTable.id,
        AppointmentTable.businessId,
        AppointmentTable.dateStart,
        AppointmentTable.dateEnd,
        AppointmentTable.createdAt,
        AppointmentTable.updatedAt,
        AppointmentBusinessTable.name,
        AppointmentBusinessTable.address,
        AppointmentBusinessTable.timeZone,
    )

    private fun scheduledStartingIn(startingIn: ClosedRange<Instant>): Op<Boolean> {
        val scheduled = AppointmentTable.status eq AppointmentStatus.SCHEDULED
        return scheduled and AppointmentTable.dateStart.between(startingIn.start, startingIn.endInclusive)
    }

    private fun notClaimed(kind: ReminderKind): Op<Boolean> {
        val claimed = SentReminderTable
            .select(SentReminderTable.appointmentId)
            .where {
                (SentReminderTable.appointmentId eq AppointmentTable.id) and
                    (SentReminderTable.kind eq kind) and
                    (SentReminderTable.startsAt eq AppointmentTable.dateStart)
            }
        return notExists(claimed)
    }

    private fun notSummarized(day: LocalDate): Op<Boolean> {
        val summarized = SentDaySummaryTable
            .select(SentDaySummaryTable.employeeUserId)
            .where {
                (SentDaySummaryTable.employeeUserId eq AppointmentTable.employeeUserId) and
                    (SentDaySummaryTable.businessId eq AppointmentTable.businessId) and
                    (SentDaySummaryTable.day eq day)
            }
        return notExists(summarized)
    }

    private fun employeeNotSuspended(): Op<Boolean> {
        val suspended = AppointmentPermissionGrantsTable
            .select(AppointmentPermissionGrantsTable.userId)
            .where {
                (AppointmentPermissionGrantsTable.userId eq AppointmentTable.employeeUserId) and
                    (AppointmentPermissionGrantsTable.businessId eq AppointmentTable.businessId) and
                    (AppointmentPermissionGrantsTable.suspended eq true)
            }
        return notExists(suspended)
    }

    private fun bitsWith(bit: Byte): List<Byte> {
        return (0..ALL_OFFSET_BITS).map { it.toByte() }.filter { it and bit != 0.toByte() }
    }

    private fun candidates(query: Query, recipient: (ResultRow) -> Uuid): List<ReminderCandidate> {
        val rows = query.toList()
        val serviceNames = serviceNames(rows.map { it[AppointmentTable.id].value })
        return rows.map { row ->
            val appointmentId = row[AppointmentTable.id].value
            ReminderCandidate(
                appointmentId = appointmentId,
                businessId = row[AppointmentTable.businessId].value,
                recipientUserId = recipient(row),
                from = row[AppointmentTable.dateStart],
                to = row[AppointmentTable.dateEnd],
                changedAt = row[AppointmentTable.updatedAt] ?: row[AppointmentTable.createdAt],
                timeZone = TimeZone.of(row[AppointmentBusinessTable.timeZone]),
                businessName = row[AppointmentBusinessTable.name],
                address = row[AppointmentBusinessTable.address],
                serviceNames = serviceNames[appointmentId].orEmpty(),
            )
        }
    }

    private fun serviceNames(appointmentIds: List<Uuid>): Map<Uuid, List<String>> {
        if (appointmentIds.isEmpty()) return emptyMap()
        return AppointmentServicesTable
            .select(AppointmentServicesTable.appointmentId, AppointmentServicesTable.serviceName)
            .where { AppointmentServicesTable.appointmentId inList appointmentIds }
            .groupBy(
                { it[AppointmentServicesTable.appointmentId].value },
                { it[AppointmentServicesTable.serviceName] },
            )
    }

    private companion object {
        const val ALL_OFFSET_BITS = 0b1111
    }
}
