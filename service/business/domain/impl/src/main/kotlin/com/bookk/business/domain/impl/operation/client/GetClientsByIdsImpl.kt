package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.client.entity.toRemote
import com.bookk.business.domain.api.client.operation.GetClientsByIds
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class GetClientsByIdsImpl(
    private val clientDataSource: ClientDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val transactionManager: TransactionManager,
) : GetClientsByIds {
    override suspend fun invoke(
        requestUserId: Uuid,
        businessId: Uuid,
        ids: List<Uuid>,
    ): Result<List<ClientRemote>> {
        if (ids.size > GetClientsByIds.MAX_IDS) return Result.failure(GetClientsByIds.Error.TooManyIds())
        val requestedIds = ids.distinct()
        if (requestedIds.isEmpty()) return Result.success(emptyList())
        return transactionManager.transaction {
            businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.CLIENTS)
                .assert(PermissionAction.VIEW)
            val clientsById = clientDataSource.getClientsByIds(businessId, requestedIds).associateBy { it.id }
            requestedIds.mapNotNull { clientsById[it]?.toRemote() }
        }
    }
}
