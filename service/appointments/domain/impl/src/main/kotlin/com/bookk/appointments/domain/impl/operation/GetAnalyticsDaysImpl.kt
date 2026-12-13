package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AnalyticsDay
import com.bookk.appointments.domain.api.entity.AnalyticsDays
import com.bookk.appointments.domain.api.entity.AnalyticsExpiredRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.operation.GetAnalyticsDays
import com.bookk.appointments.domain.api.operation.GetAnalyticsDays.Companion.MAX_DAYS
import com.bookk.appointments.domain.api.operation.GetAnalyticsDays.Companion.REQUEST_HISTORY_DAYS
import com.bookk.appointments.domain.datasource.AppointmentAnalyticsDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.joda.money.CurrencyUnit
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import com.bookk.core.domain.entity.Error as CoreError

internal class GetAnalyticsDaysImpl(
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val permissionDataSource: AppointmentPermissionDataSource,
    private val analyticsDataSource: AppointmentAnalyticsDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : GetAnalyticsDays {

    override suspend fun invoke(userId: Uuid, businessId: Uuid, from: LocalDate, to: LocalDate): Result<AnalyticsDays> {
        if (!isValidRange(from, to)) return Result.failure(GetAnalyticsDays.Error.RangeInvalid())
        return transactionManager.transaction {
            val business = getEnabledBusiness(businessId)
            val employeeUserId = scopeOf(userId, business)
            val window = AnalyticsWindow(from, to, business.timeZone, clock.now())
            val days = AnalyticsDayTotals(window.timeZone, window.now, window.requestHistoryStart).build(
                appointments = analyticsDataSource.getAppointments(businessId, employeeUserId, window.startsDuring),
                visits = analyticsDataSource.getCompletedVisits(businessId, employeeUserId, window.startsDuring),
                requests = getRequests(businessId, employeeUserId, window),
                expiredRequests = getExpiredRequests(businessId, employeeUserId, window),
            )
            business.analyticsDays(days)
        }
    }

    private fun isValidRange(from: LocalDate, to: LocalDate): Boolean {
        val isInCalendar = from.year >= MIN_YEAR && to.year <= MAX_YEAR
        return isInCalendar && from.daysUntil(to) + 1 in 1..MAX_DAYS
    }

    private suspend fun getEnabledBusiness(businessId: Uuid): BusinessSnapshot {
        val business = subscriptionDataSource.getBusinessSnapshot(businessId)
        if (business == null || !business.isEnabled) throw CoreError.NotFound()
        return business
    }

    private suspend fun scopeOf(userId: Uuid, business: BusinessSnapshot): Uuid? {
        if (business.ownerUserId == userId) return null
        if (permissionDataSource.isMember(userId, business.id)) return userId
        throw GetAnalyticsDays.Error.AccessDenied()
    }

    private suspend fun getRequests(
        businessId: Uuid,
        employeeUserId: Uuid?,
        window: AnalyticsWindow,
    ): List<AnalyticsRequest> {
        val createdDuring = window.requestsDuring ?: return emptyList()
        return analyticsDataSource.getRequests(businessId, employeeUserId, createdDuring)
    }

    private suspend fun getExpiredRequests(
        businessId: Uuid,
        employeeUserId: Uuid?,
        window: AnalyticsWindow,
    ): List<AnalyticsExpiredRequest> {
        val expiredDuring = window.requestsDuring ?: return emptyList()
        return analyticsDataSource.getExpiredRequests(businessId, employeeUserId, expiredDuring)
    }

    private fun BusinessSnapshot.analyticsDays(days: List<AnalyticsDay>): AnalyticsDays {
        val currencyUnit = CurrencyUnit.of(currency)
        return AnalyticsDays(currency = currencyUnit.code, scale = currencyUnit.decimalPlaces, days = days)
    }

    private class AnalyticsWindow(from: LocalDate, to: LocalDate, val timeZone: TimeZone, val now: Instant) {
        val startsDuring: OpenEndRange<Instant> = from.startOfDay()..<to.nextDay().startOfDay()
        val requestHistoryStart: LocalDate = now.toLocalDateTime(timeZone).date.minus(REQUEST_HISTORY)
        val requestsDuring: OpenEndRange<Instant>? = maxOf(from, requestHistoryStart)
            .takeIf { it <= to }
            ?.let { it.startOfDay()..<startsDuring.endExclusive }

        private fun LocalDate.startOfDay(): Instant {
            return atStartOfDayIn(timeZone)
        }

        private fun LocalDate.nextDay(): LocalDate {
            return plus(ONE_DAY)
        }
    }

    private companion object {
        const val MIN_YEAR = 1970
        const val MAX_YEAR = 9999
        val ONE_DAY = DatePeriod(days = 1)
        val REQUEST_HISTORY = DatePeriod(days = REQUEST_HISTORY_DAYS)
    }
}
