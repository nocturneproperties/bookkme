package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.permissions.ResourcePermission
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SyncEmployeePermission(
    private val deletedUserDataSource: DeletedUserDataSource,
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val transactionManager: TransactionManager,
) {

    suspend operator fun invoke(
        userId: Uuid,
        businessId: Uuid,
        permission: ResourcePermission,
        suspended: Boolean,
        updatedAt: Instant,
    ): Result<Unit> = transactionManager.transaction {
        if (deletedUserDataSource.isDeletedForShare(userId)) return@transaction
        if (!subscriptionDataSource.isBusinessEnabled(businessId)) return@transaction

        appointmentPermissionDataSource.setPermission(userId, businessId, permission, suspended, updatedAt)
    }
}
