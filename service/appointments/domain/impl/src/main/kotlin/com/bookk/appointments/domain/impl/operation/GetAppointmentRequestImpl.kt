package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.operation.GetAppointmentRequest
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class GetAppointmentRequestImpl(
    private val requestDataSource: AppointmentRequestDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val requestConflicts: RequestConflicts,
    private val transactionManager: TransactionManager,
) : GetAppointmentRequest {
    override suspend fun invoke(
        userId: Uuid,
        requestId: Uuid,
    ): Result<AppointmentRequest> = transactionManager.transaction {
        val request = requestDataSource.get(requestId) ?: throw Error.NotFound()
        appointmentPermissionDataSource.getPermission(userId, request.businessId).assert(PermissionAction.VIEW)

        requestConflicts.attachTo(request)
    }
}
