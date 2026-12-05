package com.bookk.appointments.domain.datasource

import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import kotlin.uuid.Uuid

interface ClientAppointmentStatsDataSource {
    suspend fun get(businessId: Uuid, clientId: Uuid): ClientAppointmentStats

    suspend fun record(change: AppointmentStatusChange)

    suspend fun recordAll(changes: Collection<AppointmentStatusChange>)

    suspend fun mergeClients(businessId: Uuid, fromClientIds: Collection<Uuid>, toClientId: Uuid)

    suspend fun deleteForClient(businessId: Uuid, clientId: Uuid)

    suspend fun deleteForClients(clientIds: Collection<Uuid>)
}
