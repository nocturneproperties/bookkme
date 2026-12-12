package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.appointments.domain.api.operation.DeleteClientAppointmentData
import com.bookk.appointments.domain.api.operation.DeleteUserAppointmentData
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.encryption.SubjectKeys
import kotlin.uuid.Uuid

internal class LinkClientUser(
    private val deletedUserDataSource: DeletedUserDataSource,
    private val appointmentDataSource: AppointmentDataSource,
    private val appointmentRequestDataSource: AppointmentRequestDataSource,
    private val statsDataSource: ClientAppointmentStatsDataSource,
    private val deleteUserAppointmentData: DeleteUserAppointmentData,
    private val deletedClientDataSource: DeletedClientDataSource,
    private val deleteClientAppointmentData: DeleteClientAppointmentData,
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val subjectKeys: SubjectKeys,
    private val transactionManager: TransactionManager,
) {

    suspend operator fun invoke(
        businessId: Uuid,
        clientId: Uuid,
        userId: Uuid,
        mergedClientIds: List<Uuid>,
        contact: ClientContact?,
    ): Result<Unit> = transactionManager.transaction {
        val accountAlreadyDeleted = deletedUserDataSource.isDeletedForShare(userId)
        val clientAlreadyDeleted = deletedClientDataSource.isDeletedForShare(businessId, clientId)
        val isErased = accountAlreadyDeleted || clientAlreadyDeleted

        val moved = appointmentDataSource.reassignClients(businessId, mergedClientIds, clientId)
        statsDataSource.mergeClients(businessId, mergedClientIds, clientId)
        appointmentRequestDataSource.reassignClients(businessId, mergedClientIds, clientId)
        appointmentDataSource.linkClientUser(businessId, clientId, userId)
        appointmentRequestDataSource.linkClientUser(businessId, clientId, userId)
        if (contact != null && !isErased) updateContact(businessId, clientId, contact)
        if (moved) subscriptionDataSource.markVisitsRewritten(businessId)
        if (accountAlreadyDeleted) deleteUserAppointmentData(userId).getOrThrow()
        if (clientAlreadyDeleted) deleteClientAppointmentData(businessId, clientId).getOrThrow()
        subjectKeys.shredAll(mergedClientIds)
    }

    private suspend fun updateContact(businessId: Uuid, clientId: Uuid, contact: ClientContact) {
        appointmentDataSource.updateClientContact(businessId, clientId, contact)
        appointmentRequestDataSource.updateClientContact(businessId, clientId, contact)
    }
}
