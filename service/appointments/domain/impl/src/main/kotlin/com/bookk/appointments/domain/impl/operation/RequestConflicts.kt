package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class RequestConflicts(
    private val appointmentDataSource: AppointmentDataSource,
    private val settingsDataSource: AppointmentSettingsDataSource,
    private val clock: Clock,
) {
    suspend fun attachTo(request: AppointmentRequest): AppointmentRequest {
        return attachTo(request.businessId, listOf(request)).single()
    }

    suspend fun attachTo(businessId: Uuid, requests: List<AppointmentRequest>): List<AppointmentRequest> {
        val now = clock.now()
        val awaiting = requests.filter { it.isAwaitingAnswer(now) }
        if (awaiting.isEmpty()) return requests
        val gap = settingsDataSource.get(businessId)?.bookingGap() ?: return requests

        val appointments = appointmentDataSource.getBlocking(businessId, awaiting, gap)
        val conflicts = awaiting.associate { request ->
            request.id to appointments.filter { request.isBlockedBy(it, gap) }
        }
        return requests.map { it.copy(conflicts = conflicts[it.id].orEmpty()) }
    }
}
