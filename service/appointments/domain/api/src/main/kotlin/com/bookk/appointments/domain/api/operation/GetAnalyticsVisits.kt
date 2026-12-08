package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.AnalyticsVisits
import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface GetAnalyticsVisits {
    suspend operator fun invoke(userId: Uuid, businessId: Uuid, since: String?): Result<AnalyticsVisits>

    sealed interface Error {
        class SyncTokenInvalid :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.ANALYTICS_SYNC_TOKEN_INVALID,
                message = "The sync token is not one the server gave, drop it to download the full history",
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
        const val FULL_SYNC_AFTER_DAYS = 7
        const val OVERLAP_DAYS = 8
    }
}
