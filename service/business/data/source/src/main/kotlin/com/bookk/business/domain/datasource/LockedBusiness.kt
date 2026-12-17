package com.bookk.business.domain.datasource

import com.bookk.business.domain.api.business.entity.BusinessLimits
import kotlinx.datetime.TimeZone

data class LockedBusiness(val currencyCode: String, val limits: BusinessLimits, val timeZone: TimeZone) {
    companion object {
        fun stub(
            currencyCode: String = "USD",
            limits: BusinessLimits = BusinessLimits.stub(),
            timeZone: TimeZone = TimeZone.UTC,
        ): LockedBusiness {
            return LockedBusiness(currencyCode, limits, timeZone)
        }
    }
}
