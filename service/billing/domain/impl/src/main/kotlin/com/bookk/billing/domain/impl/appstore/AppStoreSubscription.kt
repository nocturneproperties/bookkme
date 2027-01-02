package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.model.AutoRenewStatus
import com.apple.itunes.storekit.model.JWSRenewalInfoDecodedPayload
import com.apple.itunes.storekit.model.JWSTransactionDecodedPayload
import com.apple.itunes.storekit.model.OfferDiscountType
import com.apple.itunes.storekit.model.Status
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.impl.tier.SubscriptionProduct
import kotlin.time.Instant
import kotlin.uuid.toKotlinUuid

internal class AppStoreSubscription(
    private val status: Status,
    private val transaction: JWSTransactionDecodedPayload,
    private val renewalInfo: JWSRenewalInfoDecodedPayload,
) {

    val productId: String = transaction.productId

    private val periodEndsAt = Instant.fromEpochMilliseconds(transaction.expiresDate)
    private val graceEndsAt = renewalInfo.gracePeriodExpiresDate?.let { Instant.fromEpochMilliseconds(it) }
    private val refundedAt = transaction.revocationDate?.let { Instant.fromEpochMilliseconds(it) }

    fun toStoreSubscription(product: SubscriptionProduct): StoreSubscription {
        return StoreSubscription(
            purchaseAccountId = transaction.appAccountToken?.toKotlinUuid(),
            tierId = product.tierId,
            period = product.period,
            status = subscriptionStatus(),
            trial = transaction.offerDiscountType == OfferDiscountType.FREE_TRIAL,
            renews = renewalInfo.autoRenewStatus == AutoRenewStatus.ON,
            periodEndsAt = periodEndsAt,
            graceEndsAt = graceEndsAt,
            endedAt = endedAt(),
            recoverable = status == Status.BILLING_RETRY,
            replacedSourceId = null,
            awaitsAcknowledgement = false,
        )
    }

    private fun subscriptionStatus(): SubscriptionStatus {
        return when (status) {
            Status.ACTIVE -> SubscriptionStatus.ACTIVE
            Status.BILLING_GRACE_PERIOD -> SubscriptionStatus.GRACE
            Status.BILLING_RETRY, Status.EXPIRED, Status.REVOKED -> SubscriptionStatus.EXPIRED
        }
    }

    private fun endedAt(): Instant? {
        return when (status) {
            Status.ACTIVE, Status.BILLING_GRACE_PERIOD -> null
            Status.BILLING_RETRY, Status.EXPIRED -> graceEndsAt ?: periodEndsAt
            Status.REVOKED -> minOf(refundedAt ?: periodEndsAt, periodEndsAt)
        }
    }
}
