package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.client.entity.ClientAnalytics
import com.bookk.business.domain.api.client.operation.GetClientAnalytics
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GetClientAnalyticsImpl(
    private val businessDataSource: BusinessDataSource,
    private val clientDataSource: ClientDataSource,
    private val transactionManager: TransactionManager,
) : GetClientAnalytics {

    override suspend fun invoke(
        userId: Uuid,
        businessId: Uuid,
        from: LocalDate,
        to: LocalDate,
    ): Result<ClientAnalytics> {
        if (!isValidRange(from, to)) return Result.failure(GetClientAnalytics.Error.RangeInvalid())
        return transactionManager.transaction {
            val business = getOwnedBusiness(userId, businessId)
            clientDataSource.getClientAnalytics(businessId, business.timeZone.daysFrom(from, to))
        }
    }

    private fun isValidRange(from: LocalDate, to: LocalDate): Boolean {
        val isInCalendar = from.year >= MIN_YEAR && to.year <= MAX_YEAR
        return isInCalendar && from <= to
    }

    private suspend fun getOwnedBusiness(userId: Uuid, businessId: Uuid): Business {
        val business = businessDataSource.getBusinessById(businessId) ?: throw Error.NotFound()
        if (business.ownerId != userId) throw GetClientAnalytics.Error.AccessDenied()
        return business
    }

    private fun TimeZone.daysFrom(from: LocalDate, to: LocalDate): OpenEndRange<Instant> {
        val dayAfterLast = to.plus(ONE_DAY)
        return from.atStartOfDayIn(this)..<dayAfterLast.atStartOfDayIn(this)
    }

    private companion object {
        const val MIN_YEAR = 1970
        const val MAX_YEAR = 9999
        val ONE_DAY = DatePeriod(days = 1)
    }
}
