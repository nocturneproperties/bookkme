package com.bookk.auth.domain.impl.operation

import com.bookk.auth.domain.datasource.AccountDeletionDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.server.auth.client.AuthEvent
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AccountDeletionScheduler(
    private val accountDeletionDataSource: AccountDeletionDataSource,
    private val eventProducer: StandardEventProducer,
) {
    suspend fun schedule(authId: Uuid, userId: Uuid): Instant {
        val pending = accountDeletionDataSource.get(authId)
        if (pending != null) return pending.deletesAt

        val requestedAt = Clock.System.now()
        val deletesAt = requestedAt + GRACE_PERIOD
        accountDeletionDataSource.schedule(authId, requestedAt, deletesAt)
        eventProducer.send(AuthEvent.AccountDeletionScheduled(userId, deletesAt, reminder = false))
        return deletesAt
    }

    suspend fun cancel(authId: Uuid, userId: Uuid) {
        if (accountDeletionDataSource.cancel(authId)) {
            eventProducer.send(AuthEvent.AccountDeletionCancelled(userId))
        }
    }

    companion object {
        val GRACE_PERIOD = 7.days
    }
}
