package com.bookk.business.domain.impl.operation.user

import com.bookk.business.domain.api.client.entity.ClientDetailsChange
import com.bookk.business.domain.api.client.entity.ClientMerge
import com.bookk.business.domain.api.user.operation.SyncUserProfile
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.business.client.api.event.ClientDetails
import library.encryption.SubjectKeys
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SyncUserProfileImpl(
    private val transactionManager: TransactionManager,
    private val clientDataSource: ClientDataSource,
    private val employeeDataSource: EmployeeDataSource,
    private val eventProducer: StandardEventProducer,
    private val subjectKeys: SubjectKeys,
) : SyncUserProfile {
    override suspend fun invoke(
        userId: Uuid,
        name: String,
        lastName: String,
        email: String,
        phone: String?,
        telegramUsername: String?,
        updatedAt: Instant,
    ): Result<Unit> = transactionManager.transaction {
        val merges = clientDataSource.findClientMergesForUser(userId, email, updatedAt)
        val mergedClientIds = merges.map { it.fromClientId }
        clientDataSource.deleteClients(mergedClientIds)
        clientDataSource.suspendClients(suspensionsOfKeptClients(merges))
        val changes = clientDataSource.updateIntegratedClients(
            userId,
            name,
            lastName,
            email,
            phone,
            telegramUsername,
            updatedAt,
        )
        employeeDataSource.updateIntegratedEmployees(userId, name, lastName, email, phone, updatedAt)
        val keptClientIds = announceLinks(userId, merges, changes)
        announceUpdates(changes.filterNot { it.client.id in keptClientIds })
        subjectKeys.shredAll(mergedClientIds)
    }

    private fun suspensionsOfKeptClients(merges: List<ClientMerge>): Map<Uuid, Instant> {
        return buildMap {
            merges.forEach { merge -> merge.fromClientSuspendedAt?.let { put(merge.toClientId, it) } }
        }
    }

    private suspend fun announceLinks(
        userId: Uuid,
        merges: List<ClientMerge>,
        changes: List<ClientDetailsChange>,
    ): Set<Uuid> {
        val detailsByClientId = changes.associate { it.client.id to ClientDetails.of(it.client) }
        val links = merges.groupBy { it.toClientId }.values.map { merged -> linkOf(userId, merged, detailsByClientId) }
        links.forEach { eventProducer.send(it) }
        return links.map { it.clientId }.toSet()
    }

    private fun linkOf(
        userId: Uuid,
        merged: List<ClientMerge>,
        detailsByClientId: Map<Uuid, ClientDetails>,
    ): BusinessEvent.ClientLinked {
        val kept = merged.first()
        return BusinessEvent.ClientLinked(
            kept.businessId,
            clientId = kept.toClientId,
            userId = userId,
            details = detailsByClientId[kept.toClientId],
            mergedClientIds = merged.map { it.fromClientId },
        )
    }

    private suspend fun announceUpdates(changes: List<ClientDetailsChange>) {
        changes.forEach { eventProducer.send(it.toClientUpdated()) }
    }

    private fun ClientDetailsChange.toClientUpdated(): BusinessEvent.ClientUpdated {
        return BusinessEvent.ClientUpdated(businessId, client.id, client.userId, ClientDetails.of(client))
    }
}
