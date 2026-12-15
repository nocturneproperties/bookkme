package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.AppointmentRequest
import kotlin.uuid.Uuid

interface GetAppointmentRequest {
    suspend operator fun invoke(userId: Uuid, requestId: Uuid): Result<AppointmentRequest>
}
