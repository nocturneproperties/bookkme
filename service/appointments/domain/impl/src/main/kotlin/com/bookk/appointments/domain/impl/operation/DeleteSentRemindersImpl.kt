package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.operation.DeleteSentReminders
import com.bookk.appointments.domain.datasource.AppointmentReminderDataSource
import com.bookk.core.domain.datasource.transaction.TransactionIsolation
import com.bookk.core.domain.datasource.transaction.TransactionManager
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

internal class DeleteSentRemindersImpl(
    private val reminderDataSource: AppointmentReminderDataSource,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : DeleteSentReminders {
    override suspend fun invoke(): Result<Unit> = transactionManager.transaction(TransactionIsolation.READ_COMMITTED) {
        reminderDataSource.deleteSentBefore(clock.now() - RETENTION)
    }

    private companion object {
        val RETENTION = 1.days
    }
}
