package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.AnalyticsDays
import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

interface GetAnalyticsDays {
    suspend operator fun invoke(userId: Uuid, businessId: Uuid, from: LocalDate, to: LocalDate): Result<AnalyticsDays>

    sealed interface Error {
        class RangeInvalid :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.ANALYTICS_RANGE_INVALID,
                message = "The date range must not end before it starts and must span at most $MAX_DAYS days",
            ),
            Error

        class AccessDenied :
            BusinessError(
                statusCode = HttpStatusCode.Forbidden.value,
                code = AppointmentErrorCodes.ANALYTICS_ACCESS_DENIED,
                message = "Only the owner and the employees of the business can read its analytics",
            ),
            Error
    }

    companion object {
        const val MAX_DAYS = 92
        const val REQUEST_HISTORY_DAYS = 60
    }
}
