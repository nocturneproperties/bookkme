package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.uuid.Uuid

internal class UpdateClientContact(
    private val deletedUserDataSource: DeletedUserDataSource,
    private val deletedClientDataSource: DeletedClientDataSource,
    private val appointmentDataSource: AppointmentDataSource,
    private val appointmentRequestDataSource: AppointmentRequestDataSource,
    private val transactionManager: TransactionManager,
) {

    suspend operator fun invoke(
        businessId: Uuid,
        clientId: Uuid,
        userId: Uuid?,
        contact: ClientContact,
    ): Result<Unit> = transactionManager.transaction {
        if (isErased(businessId, clientId, userId)) return@transaction

        appointmentDataSource.updateClientContact(businessId, clientId, contact)
        appointmentRequestDataSource.updateClientContact(businessId, clientId, contact)
    }

    private suspend fun isErased(businessId: Uuid, clientId: Uuid, userId: Uuid?): Boolean {
        val isAccountDeleted = userId != null && deletedUserDataSource.isDeletedForShare(userId)
        return isAccountDeleted || deletedClientDataSource.isDeletedForShare(businessId, clientId)
    }
}
