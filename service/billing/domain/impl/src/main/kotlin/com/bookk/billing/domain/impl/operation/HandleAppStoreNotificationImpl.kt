package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.HandleAppStoreNotification
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.impl.appstore.AppStoreServers
import org.slf4j.Logger
import org.slf4j.LoggerFactory

internal class HandleAppStoreNotificationImpl(
    private val appStoreServers: AppStoreServers?,
    private val refreshSubscription: RefreshSubscription,
) : HandleAppStoreNotification {

    override suspend fun invoke(signedPayload: String): Result<Unit> {
        val servers = appStoreServers
            ?: return Result.failure(HandleAppStoreNotification.Error.StoreUnavailable())
        val notification = servers.verifyNotification(signedPayload)
            ?: return Result.failure(HandleAppStoreNotification.Error.NotificationInvalid())
        logger.info("App Store sent ${notification.description}")

        val subscriptionId = notification.subscriptionId ?: return Result.success(Unit)
        return refreshSubscription(SubscriptionSource.APP_STORE, subscriptionId.toSourceId())
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(HandleAppStoreNotificationImpl::class.java)
    }
}
