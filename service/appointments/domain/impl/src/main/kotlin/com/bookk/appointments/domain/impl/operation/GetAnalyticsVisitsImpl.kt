package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AnalyticsClientVisit
import com.bookk.appointments.domain.api.entity.AnalyticsClientVisits
import com.bookk.appointments.domain.api.entity.AnalyticsSyncToken
import com.bookk.appointments.domain.api.entity.AnalyticsVisit
import com.bookk.appointments.domain.api.entity.AnalyticsVisits
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.operation.GetAnalyticsVisits
import com.bookk.appointments.domain.api.operation.GetAnalyticsVisits.Companion.FULL_SYNC_AFTER_DAYS
import com.bookk.appointments.domain.api.operation.GetAnalyticsVisits.Companion.OVERLAP_DAYS
import com.bookk.appointments.domain.datasource.AppointmentAnalyticsDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import org.joda.money.CurrencyUnit
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid
import com.bookk.core.domain.entity.Error as CoreError

internal class GetAnalyticsVisitsImpl(
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val permissionDataSource: AppointmentPermissionDataSource,
    private val analyticsDataSource: AppointmentAnalyticsDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : GetAnalyticsVisits {

    override suspend fun invoke(userId: Uuid, businessId: Uuid, since: String?): Result<AnalyticsVisits> {
        val now = clock.now()
        val token = since?.let { decodeIssuedBy(it, now) }
        if (since != null && token == null) return Result.failure(GetAnalyticsVisits.Error.SyncTokenInvalid())
        return transactionManager.transaction {
            val business = getEnabledBusiness(businessId)
            val employeeUserId = scopeOf(userId, business)
            val visitsFrom = token?.let { visitsFrom(it, business, employeeUserId, now) }
            val startingFrom = visitsFrom?.atStartOfDayIn(business.timeZone)
            val visits = analyticsDataSource.getClientVisits(businessId, employeeUserId, startingFrom)
            val scheduledClientIds = analyticsDataSource.getScheduledClientIds(businessId, employeeUserId, now)
            business.analyticsVisits(
                visitsFrom = visitsFrom,
                syncToken = AnalyticsSyncToken(now, businessId, employeeUserId),
                encoding = VisitEncoding(visits, business.timeZone),
                scheduledClientIds = scheduledClientIds,
            )
        }
    }

    private fun decodeIssuedBy(since: String, now: Instant): AnalyticsSyncToken? {
        return AnalyticsSyncToken.decodeOrNull(since)?.takeIf { it.issuedAt <= now }
    }

    private suspend fun getEnabledBusiness(businessId: Uuid): BusinessSnapshot {
        val business = subscriptionDataSource.getBusinessSnapshot(businessId)
        if (business == null || !business.isEnabled) throw CoreError.NotFound()
        return business
    }

    private suspend fun scopeOf(userId: Uuid, business: BusinessSnapshot): Uuid? {
        if (business.ownerUserId == userId) return null
        if (permissionDataSource.isMember(userId, business.id)) return userId
        throw GetAnalyticsVisits.Error.AccessDenied()
    }

    private suspend fun visitsFrom(
        token: AnalyticsSyncToken,
        business: BusinessSnapshot,
        employeeUserId: Uuid?,
        now: Instant,
    ): LocalDate? {
        if (!token.isFor(business.id, employeeUserId) || isFullSyncDue(token, business.id, now)) return null
        val overlapStart = token.issuedAt.dateIn(business.timeZone).minus(OVERLAP)
        return getEarliestEditableStart(token, business, employeeUserId, overlapStart) ?: overlapStart
    }

    private suspend fun isFullSyncDue(token: AnalyticsSyncToken, businessId: Uuid, now: Instant): Boolean {
        return now - token.issuedAt > FULL_SYNC_AFTER || isRewrittenSince(token, businessId)
    }

    private suspend fun isRewrittenSince(token: AnalyticsSyncToken, businessId: Uuid): Boolean {
        val rewrittenAt = subscriptionDataSource.getVisitsRewrittenAt(businessId) ?: return false
        return rewrittenAt > token.issuedAt - COMMIT_MARGIN
    }

    private suspend fun getEarliestEditableStart(
        token: AnalyticsSyncToken,
        business: BusinessSnapshot,
        employeeUserId: Uuid?,
        before: LocalDate,
    ): LocalDate? {
        val earliestStart = analyticsDataSource.getEarliestStartEndingFrom(
            businessId = business.id,
            employeeUserId = employeeUserId,
            endingFrom = token.issuedAt - Appointment.EDIT_WINDOW - COMMIT_MARGIN,
            startingBefore = before.atStartOfDayIn(business.timeZone),
        )
        return earliestStart?.dateIn(business.timeZone)
    }

    private fun BusinessSnapshot.analyticsVisits(
        visitsFrom: LocalDate?,
        syncToken: AnalyticsSyncToken,
        encoding: VisitEncoding,
        scheduledClientIds: Set<Uuid>,
    ): AnalyticsVisits {
        val currencyUnit = CurrencyUnit.of(currency)
        return AnalyticsVisits(
            currency = currencyUnit.code,
            scale = currencyUnit.decimalPlaces,
            full = visitsFrom == null,
            visitsFrom = visitsFrom,
            syncToken = syncToken.encode(),
            employeeIds = encoding.employeeIds,
            clients = encoding.clients,
            scheduledClientIds = scheduledClientIds.toList(),
        )
    }

    private class VisitEncoding(visits: List<AnalyticsClientVisit>, private val timeZone: TimeZone) {
        val employeeIds: List<Uuid> = visits.map { it.employeeId }.distinct()
        private val employeeIndexes = employeeIds.withIndex().associate { (index, id) -> id to index }
        val clients: List<AnalyticsClientVisits> = visits
            .groupBy { it.clientId }
            .map { (clientId, ofClient) -> AnalyticsClientVisits(clientId, encode(ofClient)) }

        private fun encode(ofClient: List<AnalyticsClientVisit>): List<AnalyticsVisit> {
            val sorted = ofClient.sortedBy { it.start }
            return sorted.zip(dayDeltasOf(sorted)) { visit, dayDelta ->
                AnalyticsVisit(
                    dayDelta = dayDelta,
                    employee = employeeIndexes.getValue(visit.employeeId),
                    status = visit.status,
                    finalPrice = visit.finalPrice,
                    hasAccount = visit.hasAccount,
                )
            }
        }

        private fun dayDeltasOf(sorted: List<AnalyticsClientVisit>): List<Int> {
            val epochDays = sorted.map { it.start.dateIn(timeZone).toEpochDays().toInt() }
            return (listOf(0) + epochDays).zipWithNext { previous, day -> day - previous }
        }
    }

    private companion object {
        fun Instant.dateIn(timeZone: TimeZone): LocalDate {
            return toLocalDateTime(timeZone).date
        }

        val FULL_SYNC_AFTER = FULL_SYNC_AFTER_DAYS.days
        val OVERLAP = DatePeriod(days = OVERLAP_DAYS)
        val COMMIT_MARGIN = 5.minutes
    }
}
