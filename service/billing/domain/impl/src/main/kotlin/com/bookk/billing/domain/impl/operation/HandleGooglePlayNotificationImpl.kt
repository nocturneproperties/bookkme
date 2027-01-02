package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.HandleGooglePlayNotification
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.impl.googleplay.GooglePlayNotifications
import com.bookk.core.domain.entity.runSuspendCatching
import org.slf4j.Logger
import org.slf4j.LoggerFactory

internal class HandleGooglePlayNotificationImpl(
    private val googlePlayNotifications: GooglePlayNotifications?,
    private val refreshSubscription: RefreshSubscription,
) : HandleGooglePlayNotification {

    override suspend fun invoke(pushToken: String, data: String): Result<Unit> {
        val notifications = googlePlayNotifications
            ?: return Result.failure(HandleGooglePlayNotification.Error.StoreUnavailable())
        val notification = runSuspendCatching { notifications.verify(pushToken, data) }
            .getOrElse { return Result.failure(HandleGooglePlayNotification.Error.StoreUnavailable()) }
            ?: return Result.failure(HandleGooglePlayNotification.Error.NotificationInvalid())
        logger.info("Google Play sent ${notification.description}")

        val purchaseToken = notification.purchaseToken ?: return Result.success(Unit)
        return refreshSubscription(SubscriptionSource.GOOGLE_PLAY, SourceSubscriptionId(purchaseToken))
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(HandleGooglePlayNotificationImpl::class.java)
    }
}
