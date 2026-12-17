package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.AppointmentErrorCodes
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface EditSettings {
    suspend operator fun invoke(userId: Uuid, update: AppointmentSettingsUpdate): Result<AppointmentSettings>

    sealed interface Error {
        class ClientRemindersInvalid :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.CLIENT_REMINDERS_INVALID,
                message = "Choose at most two different client reminders",
            ),
            Error

        class MaxBookingDaysAheadInvalid :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = AppointmentErrorCodes.MAX_BOOKING_DAYS_AHEAD_INVALID,
                message = "Booking limit must be from 1 to 730 days",
            ),
            Error
    }
}
