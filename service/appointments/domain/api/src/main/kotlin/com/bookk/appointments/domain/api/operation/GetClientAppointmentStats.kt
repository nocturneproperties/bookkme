package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import kotlin.uuid.Uuid

interface GetClientAppointmentStats {
    suspend operator fun invoke(userId: Uuid, businessId: Uuid, clientId: Uuid): Result<ClientAppointmentStats>
}
