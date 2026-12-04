package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.uuid.Uuid

internal class EndAppointmentsDemo(
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val transactionManager: TransactionManager,
) {

    suspend operator fun invoke(ownerUserId: Uuid): Result<Unit> = transactionManager.transaction {
        subscriptionDataSource.endDemoOfBusinessesOwnedBy(ownerUserId)
    }
}
