package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import com.bookk.appointments.domain.api.operation.GetClientAppointmentStats
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class GetClientAppointmentStatsImpl(
    private val statsDataSource: ClientAppointmentStatsDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val transactionManager: TransactionManager,
) : GetClientAppointmentStats {
    override suspend fun invoke(
        userId: Uuid,
        businessId: Uuid,
        clientId: Uuid,
    ): Result<ClientAppointmentStats> = transactionManager.transaction {
        appointmentPermissionDataSource.getPermission(userId, businessId).assert(PermissionAction.VIEW)
        statsDataSource.get(businessId, clientId)
    }
}
