package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentServicesTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentTable
import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsClientVisit
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsExpiredRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.AnalyticsServiceLine
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.datasource.AppointmentAnalyticsDataSource
import com.bookk.core.data.DataSource
import org.jetbrains.exposed.v1.core.Expression
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.booleanLiteral
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.intLiteral
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.min
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.unionAll
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentAnalyticsDataSourceImpl : DataSource(), AppointmentAnalyticsDataSource {

    override suspend fun getAppointments(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startsDuring: OpenEndRange<Instant>,
    ): List<AnalyticsAppointment> = dbQuery {
        AppointmentTable
            .select(
                AppointmentTable.employeeId,
                AppointmentTable.dateStart,
                AppointmentTable.dateEnd,
                AppointmentTable.status,
                AppointmentTable.basePriceUnscaled,
                AppointmentTable.finalPriceUnscaled,
                AppointmentTable.createdAt,
                AppointmentTable.requestedAt,
                AppointmentTable.resolvedAt,
            )
            .where { appointmentsOf(businessId, employeeUserId, startsDuring) }
            .map {
                AnalyticsAppointment(
                    employeeId = it[AppointmentTable.employeeId],
                    start = it[AppointmentTable.dateStart],
                    end = it[AppointmentTable.dateEnd],
                    status = it[AppointmentTable.status],
                    basePrice = it[AppointmentTable.basePriceUnscaled],
                    finalPrice = it[AppointmentTable.finalPriceUnscaled],
                    createdAt = it[AppointmentTable.createdAt],
                    requestedAt = it[AppointmentTable.requestedAt],
                    resolvedAt = it[AppointmentTable.resolvedAt],
                )
            }
    }

    override suspend fun getCompletedVisits(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startsDuring: OpenEndRange<Instant>,
    ): List<AnalyticsCompletedVisit> = dbQuery {
        val completed = appointmentsOf(businessId, employeeUserId, startsDuring) and
            (AppointmentTable.status eq AppointmentStatus.COMPLETED)
        val lineCount = intLiteral(1)
        val isAdjusted = booleanLiteral(false)
        val booked = (AppointmentTable innerJoin AppointmentServicesTable)
            .select(
                AppointmentTable.id,
                AppointmentTable.employeeId,
                AppointmentTable.dateStart,
                AppointmentServicesTable.serviceId,
                AppointmentServicesTable.priceUnscaled,
                lineCount,
                isAdjusted,
            )
            .where { completed }
        val adjusted = (AppointmentTable innerJoin PriceAdjustmentTable innerJoin PriceAdjustmentServicesTable)
            .select(
                AppointmentTable.id,
                AppointmentTable.employeeId,
                AppointmentTable.dateStart,
                PriceAdjustmentServicesTable.serviceId,
                PriceAdjustmentServicesTable.priceUnscaled,
                PriceAdjustmentServicesTable.count,
                booleanLiteral(true),
            )
            .where { completed }
        booked
            .unionAll(adjusted)
            .groupBy { it[AppointmentTable.id].value }
            .values
            .map { rows ->
                val (adjustedRows, bookedRows) = rows.partition { it[isAdjusted] }
                AnalyticsCompletedVisit(
                    employeeId = rows.first()[AppointmentTable.employeeId],
                    start = rows.first()[AppointmentTable.dateStart],
                    booked = bookedRows.serviceLines(lineCount),
                    adjusted = adjustedRows.serviceLines(lineCount),
                )
            }
    }

    override suspend fun getRequests(
        businessId: Uuid,
        employeeUserId: Uuid?,
        createdDuring: OpenEndRange<Instant>,
    ): List<AnalyticsRequest> = dbQuery {
        val inWindow = (AppointmentRequestTable.businessId eq businessId) and
            (AppointmentRequestTable.createdAt greaterEq createdDuring.start) and
            (AppointmentRequestTable.createdAt less createdDuring.endExclusive)
        val scoped = employeeUserId?.let { inWindow and (AppointmentRequestTable.employeeUserId eq it) } ?: inWindow
        AppointmentRequestTable
            .select(AppointmentRequestTable.employeeId, AppointmentRequestTable.createdAt)
            .where { scoped }
            .map {
                AnalyticsRequest(
                    employeeId = it[AppointmentRequestTable.employeeId],
                    createdAt = it[AppointmentRequestTable.createdAt],
                )
            }
    }

    override suspend fun getExpiredRequests(
        businessId: Uuid,
        employeeUserId: Uuid?,
        expiredDuring: OpenEndRange<Instant>,
    ): List<AnalyticsExpiredRequest> = dbQuery {
        val expiredAt = AppointmentRequestTable.resolvedAt
        val inWindow = (AppointmentRequestTable.businessId eq businessId) and
            (AppointmentRequestTable.expired eq true) and
            (expiredAt greaterEq expiredDuring.start) and
            (expiredAt less expiredDuring.endExclusive)
        val scoped = employeeUserId?.let { inWindow and (AppointmentRequestTable.employeeUserId eq it) } ?: inWindow
        AppointmentRequestTable
            .select(AppointmentRequestTable.employeeId, expiredAt)
            .where { scoped }
            .map {
                AnalyticsExpiredRequest(
                    employeeId = it[AppointmentRequestTable.employeeId],
                    expiredAt = requireNotNull(it[expiredAt]),
                )
            }
    }

    override suspend fun getClientVisits(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startingFrom: Instant?,
    ): List<AnalyticsClientVisit> = dbQuery {
        val visits = (AppointmentTable.businessId eq businessId) and (AppointmentTable.status inList VISIT_STATUSES)
        val sinceStart = startingFrom?.let { visits and (AppointmentTable.dateStart greaterEq it) } ?: visits
        AppointmentTable
            .select(
                AppointmentTable.clientId,
                AppointmentTable.employeeId,
                AppointmentTable.dateStart,
                AppointmentTable.status,
                AppointmentTable.finalPriceUnscaled,
                AppointmentTable.clientUserId,
            )
            .where { sinceStart.ofEmployee(employeeUserId) }
            .map {
                AnalyticsClientVisit(
                    clientId = it[AppointmentTable.clientId],
                    employeeId = it[AppointmentTable.employeeId],
                    start = it[AppointmentTable.dateStart],
                    status = it[AppointmentTable.status],
                    finalPrice = it[AppointmentTable.finalPriceUnscaled],
                    hasAccount = it[AppointmentTable.clientUserId] != null,
                )
            }
    }

    override suspend fun getScheduledClientIds(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startingAfter: Instant,
    ): Set<Uuid> = dbQuery {
        val upcoming = (AppointmentTable.businessId eq businessId) and
            (AppointmentTable.status eq AppointmentStatus.SCHEDULED) and
            (AppointmentTable.dateStart greater startingAfter)
        AppointmentTable
            .select(AppointmentTable.clientId)
            .withDistinct()
            .where { upcoming.ofEmployee(employeeUserId) }
            .mapTo(mutableSetOf()) { it[AppointmentTable.clientId] }
    }

    override suspend fun getEarliestStartEndingFrom(
        businessId: Uuid,
        employeeUserId: Uuid?,
        endingFrom: Instant,
        startingBefore: Instant,
    ): Instant? = dbQuery {
        val earliestStart = AppointmentTable.dateStart.min()
        val stillEditable = (AppointmentTable.businessId eq businessId) and
            (AppointmentTable.dateEnd greaterEq endingFrom) and
            (AppointmentTable.dateStart less startingBefore)
        AppointmentTable
            .select(earliestStart)
            .where { stillEditable.ofEmployee(employeeUserId) }
            .single()[earliestStart]
    }

    private fun Op<Boolean>.ofEmployee(employeeUserId: Uuid?): Op<Boolean> {
        return employeeUserId?.let { this and (AppointmentTable.employeeUserId eq it) } ?: this
    }

    private fun appointmentsOf(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startsDuring: OpenEndRange<Instant>,
    ): Op<Boolean> {
        val inWindow = (AppointmentTable.businessId eq businessId) and
            (AppointmentTable.dateStart greaterEq startsDuring.start) and
            (AppointmentTable.dateStart less startsDuring.endExclusive)
        return inWindow.ofEmployee(employeeUserId)
    }

    private fun List<ResultRow>.serviceLines(count: Expression<Int>): List<AnalyticsServiceLine> {
        return groupBy { it[AppointmentServicesTable.serviceId] to it[AppointmentServicesTable.priceUnscaled] }
            .map { (service, rows) ->
                AnalyticsServiceLine(
                    serviceId = service.first,
                    priceUnscaled = service.second,
                    count = rows.sumOf { it[count] },
                )
            }
    }

    private companion object {
        val VISIT_STATUSES = listOf(AppointmentStatus.COMPLETED, AppointmentStatus.NO_SHOW)
    }
}
