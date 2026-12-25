package com.bookk.business.domain.datasource

import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientAnalytics
import com.bookk.business.domain.api.client.entity.ClientDetailsChange
import com.bookk.business.domain.api.client.entity.ClientMerge
import com.bookk.business.domain.api.client.entity.ClientUpdateModel
import com.bookk.business.domain.api.client.entity.ErasedClient
import com.bookk.core.domain.entity.Page
import com.bookk.core.domain.entity.PageRequest
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface ClientDataSource {
    suspend fun createDetachedClient(businessId: Uuid, client: Client.Detached): Client
    suspend fun createDetachedClients(businessId: Uuid, clients: List<Client.Detached>): List<Client>
    suspend fun getClientsPage(businessId: Uuid, page: PageRequest, query: String?): Page<Client>
    suspend fun countClients(businessId: Uuid): Long
    suspend fun getClientAnalytics(businessId: Uuid, createdDuring: OpenEndRange<Instant>): ClientAnalytics
    suspend fun getClientsByEmails(businessId: Uuid, emails: Collection<String>): List<Client>
    suspend fun getClientById(businessId: Uuid, id: Uuid): Client?
    suspend fun getClientsByIds(businessId: Uuid, ids: Collection<Uuid>): List<Client>
    suspend fun getClientForUpdate(businessId: Uuid, id: Uuid): Client?
    suspend fun getClientByUserId(businessId: Uuid, userId: Uuid): Client?
    suspend fun getOrCreateIntegratedClient(businessId: Uuid, client: Client.Integrated): Client
    suspend fun takeOverClient(businessId: Uuid, detachedClientId: Uuid, profile: Client.Integrated): Client?
    suspend fun findClientMergesForUser(userId: Uuid, email: String, updatedAt: Instant): List<ClientMerge>
    suspend fun deleteClient(businessId: Uuid, id: Uuid): Boolean
    suspend fun updateClient(businessId: Uuid, model: ClientUpdateModel): Client?
    suspend fun updateIntegratedClients(
        userId: Uuid,
        name: String,
        lastName: String,
        email: String,
        phone: String?,
        telegramUsername: String?,
        updatedAt: Instant,
    ): List<ClientDetailsChange>
    suspend fun getClientsOfUserForUpdate(userId: Uuid): List<ErasedClient>
    suspend fun getClientIdsOfBusinessesForUpdate(businessIds: Collection<Uuid>): Set<Uuid>
    suspend fun deleteClients(ids: Collection<Uuid>)
    suspend fun suspendClients(suspendedAtById: Map<Uuid, Instant>)
    suspend fun recordVisit(businessId: Uuid, clientId: Uuid, visitEnd: Instant)
    suspend fun getInactiveClientIdsForUpdate(businessId: Uuid, inactiveSince: Instant): List<Uuid>
}
