package com.bookk.business.domain.impl.operation.service

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.service.entity.ServiceGroup
import com.bookk.business.domain.api.service.operation.UpdateServiceGroup
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.RowLock
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.onConstraintFailure
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class UpdateServiceGroupImpl(
    private val dataSource: ServiceDataSource,
    private val businessDataSource: BusinessDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val transactionManager: TransactionManager,
) : UpdateServiceGroup {
    override suspend fun invoke(requestUserId: Uuid, group: ServiceGroup): Result<ServiceGroup> {
        if (!isValidName(group.name)) return Result.failure(UpdateServiceGroup.Error.ValidationError())

        return transactionManager.transaction {
            businessDataSource.lockBusiness(group.businessId, RowLock.EXCLUSIVE) ?: throw Error.NotFound()
            businessPermissionDataSource.getPermission(requestUserId, group.businessId, BusinessResource.SERVICES)
                .assert(PermissionAction.UPDATE)

            dataSource.editServiceGroup(group)
        }.onConstraintFailure {
            throw UpdateServiceGroup.Error.ServiceGroupExist()
        }
    }

    private fun isValidName(name: String): Boolean {
        return name.isNotBlank() && name.length <= ServiceGroup.MAX_NAME_LENGTH
    }
}
