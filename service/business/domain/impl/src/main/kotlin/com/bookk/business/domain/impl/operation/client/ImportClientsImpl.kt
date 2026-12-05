package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientImportResult
import com.bookk.business.domain.api.client.entity.RejectedClient
import com.bookk.business.domain.api.client.entity.toRemote
import com.bookk.business.domain.api.client.operation.ImportClients
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.business.domain.datasource.RowLock
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.onConstraintFailure
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class ImportClientsImpl(
    private val transactionManager: TransactionManager,
    private val clientDataSource: ClientDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val businessDataSource: BusinessDataSource,
) : ImportClients {
    override suspend fun invoke(
        requestUserId: Uuid,
        businessId: Uuid,
        clients: List<Client.Detached>,
    ): Result<ClientImportResult> {
        if (clients.size > ImportClients.MAX_CLIENTS) return Result.failure(ImportClients.Error.TooManyClients())
        val invalid = mutableListOf<RejectedClient>()
        val validated = clients.withIndex().mapNotNull { (index, client) ->
            runCatching { IndexedValue(index, client.validatedFields()) }
                .onFailure { failure ->
                    if (failure !is BusinessError) throw failure
                    invalid += RejectedClient(index, failure.code)
                }
                .getOrNull()
        }
        return transactionManager.transaction {
            val locked = businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) ?: throw Error.NotFound()
            businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.CLIENTS)
                .assert(PermissionAction.UPDATE)

            val rejected = invalid.toMutableList()
            val takenEmails = clientDataSource.getClientsByEmails(
                businessId,
                validated.mapNotNull { it.value.email }.distinct(),
            )
                .mapNotNull { it.email?.lowercase() }
                .toMutableSet()

            val unique = validated.filter { (index, fields) ->
                val email = fields.email?.lowercase()
                val isDuplicate = email != null && !takenEmails.add(email)
                if (isDuplicate) rejected += RejectedClient(index, BusinessErrorCodes.BUSINESS_CLIENT_EXISTS)
                !isDuplicate
            }

            val freeSlots = (locked.limits.maxClients - clientDataSource.countClients(businessId))
                .coerceIn(0L, unique.size.toLong())
                .toInt()
            rejected +=
                unique.drop(freeSlots).map {
                    RejectedClient(it.index, BusinessErrorCodes.BUSINESS_CLIENTS_LIMIT_REACHED)
                }
            val accepted = unique.take(freeSlots).map { it.value.toDetachedClient() }

            val created = if (accepted.isEmpty()) {
                emptyList()
            } else {
                clientDataSource.createDetachedClients(businessId, accepted)
            }
            ClientImportResult(
                created = created.map(Client::toRemote),
                rejected = rejected.sortedBy(RejectedClient::index),
            )
        }.onConstraintFailure { throw ImportClients.Error.ClientExist() }
    }

    private fun ClientFields.toDetachedClient(): Client.Detached {
        return Client.Detached(
            id = Uuid.random(),
            name = name,
            lastName = lastName,
            phone = phone,
            email = email,
            description = description,
            telegramUsername = telegramUsername,
        )
    }
}
