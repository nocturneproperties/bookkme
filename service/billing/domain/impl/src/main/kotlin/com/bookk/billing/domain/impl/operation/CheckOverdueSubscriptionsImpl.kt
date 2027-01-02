package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.operation.CheckOverdueSubscriptions
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.datasource.SourceReference
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.runSuspendCatching
import org.slf4j.LoggerFactory
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.uuid.Uuid

private val checkOverdueSubscriptionsLogger = LoggerFactory.getLogger(CheckOverdueSubscriptionsImpl::class.java)

internal class CheckOverdueSubscriptionsImpl(
    private val subscriptionDataSource: SubscriptionDataSource,
    private val refreshSubscription: RefreshSubscription,
    private val transactionManager: TransactionManager,
    private val clock: Clock,
) : CheckOverdueSubscriptions {

    override suspend fun invoke(): Result<Unit> {
        return runSuspendCatching {
            val results = getOverdueIds().map { check(it) }
            results.forEach { it.getOrThrow() }
        }
    }

    private suspend fun getOverdueIds(): List<Uuid> {
        val now = clock.now()
        return transactionManager.transactionOrThrow {
            subscriptionDataSource.getOverdueIds(
                since = now - GIVE_UP_AFTER,
                recoverableSince = now - STORE_RETRY_PERIOD - TIME_TO_ASK_THE_STORE,
                now = now,
            )
        }
    }

    private suspend fun check(id: Uuid): Result<Unit> {
        return runSuspendCatching {
            val reference = findSourceReference(id) ?: return@runSuspendCatching
            refreshSubscription(reference.source, reference.sourceId).getOrThrow()
        }.onFailure {
            checkOverdueSubscriptionsLogger.warn("Subscription $id could not be checked: ${it::class.simpleName}")
        }
    }

    private suspend fun findSourceReference(id: Uuid): SourceReference? {
        return transactionManager.transactionOrThrow { subscriptionDataSource.findSourceReference(id) }
    }

    private companion object {
        val GIVE_UP_AFTER = 30.days
        val STORE_RETRY_PERIOD = 60.days
        val TIME_TO_ASK_THE_STORE = 2.days
    }
}
