package com.bookk.business.domain.api.business.operation

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import library.schedule.Schedule
import kotlin.uuid.Uuid

interface UpdateBusiness {
    suspend operator fun invoke(requestUserId: Uuid, businessUpdateModel: BusinessUpdateModel): Result<Unit>

    sealed interface Error {
        class ActiveDayWithoutWorkHours :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_ACTIVE_DAY_WITHOUT_WORK_HOURS,
                message = "Active day must have at least one work hour",
            ),
            Error

        class EmptyWorkHourRange :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_EMPTY_WORK_HOUR_RANGE,
                message = "Working range must not start and end at the same time",
            ),
            Error

        class InvalidDayOffRange :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_INVALID_DAY_OFF_RANGE,
                message = "Day off range start date must not be after end date",
            ),
            Error

        class ExtraWorkDayWithoutWorkHours :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_EXTRA_WORK_DAY_WITHOUT_WORK_HOURS,
                message = "Extra working day must have at least one work hour",
            ),
            Error

        class ExtraWorkDayInPast :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_EXTRA_WORK_DAY_IN_PAST,
                message = "Extra working day must not be before today",
            ),
            Error

        class DuplicateExtraWorkDay :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_DUPLICATE_EXTRA_WORK_DAY,
                message = "Only one extra working day is allowed per date",
            ),
            Error

        class ExtraWorkDaysLimitReached :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_EXTRA_WORK_DAYS_LIMIT_REACHED,
                message = "At most ${Schedule.MAX_EXTRA_WORK_DAYS} extra working days are allowed",
            ),
            Error

        class InvalidCurrency :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_INVALID_CURRENCY,
                message = "Currency code is not a supported ISO 4217 currency",
            ),
            Error

        class CurrencyLocked :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_CURRENCY_LOCKED,
                message = "Currency cannot be changed once the business has services",
            ),
            Error

        class ClientDataRetentionOutOfRange :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_CLIENT_DATA_RETENTION_OUT_OF_RANGE,
                message = "Client data retention must be between " +
                    "${Business.CLIENT_DATA_RETENTION_MONTHS_RANGE.first} and " +
                    "${Business.CLIENT_DATA_RETENTION_MONTHS_RANGE.last} months",
            ),
            Error
    }
}
