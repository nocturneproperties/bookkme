package com.bookk.business.domain.api.client.operation

import com.bookk.business.domain.api.client.entity.ClientAnalytics
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

interface GetClientAnalytics {
    suspend operator fun invoke(userId: Uuid, businessId: Uuid, from: LocalDate, to: LocalDate): Result<ClientAnalytics>

    sealed interface Error {
        class RangeInvalid :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_ANALYTICS_RANGE_INVALID,
                message = "The date range must not end before it starts and must lie between 1970 and 9999",
            ),
            Error

        class AccessDenied :
            BusinessError(
                statusCode = HttpStatusCode.Forbidden.value,
                code = BusinessErrorCodes.BUSINESS_ANALYTICS_ACCESS_DENIED,
                message = "Only the owner of the business can read its client analytics",
            ),
            Error
    }
}
