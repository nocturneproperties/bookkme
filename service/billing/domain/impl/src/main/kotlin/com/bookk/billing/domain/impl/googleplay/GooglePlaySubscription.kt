package com.bookk.billing.domain.impl.googleplay

import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.impl.tier.SubscriptionProduct
import com.google.api.services.androidpublisher.model.SubscriptionPurchaseLineItem
import com.google.api.services.androidpublisher.model.SubscriptionPurchaseV2
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class GooglePlaySubscription(private val purchase: SubscriptionPurchaseV2) {

    val isPaid: Boolean = purchase.subscriptionState !in UNPAID_STATES

    private val currentItem: SubscriptionPurchaseLineItem by lazy {
        val startedItems = purchase.lineItems.orEmpty().filter { it.expiryTime != null }
        startedItems.maxBy { expiryOf(it) }
    }

    val productId: String get() = currentItem.productId
    val basePlanId: String get() = currentItem.offerDetails.basePlanId

    fun toStoreSubscription(product: SubscriptionProduct): StoreSubscription {
        val expiresAt = expiryOf(currentItem)
        val status = subscriptionStatus()
        return StoreSubscription(
            purchaseAccountId = purchaseAccountId(),
            tierId = product.tierId,
            period = product.period,
            status = status,
            trial = currentItem.offerPhase?.freeTrial != null,
            renews = purchase.lineItems.any { it.autoRenewingPlan?.autoRenewEnabled == true },
            periodEndsAt = expiresAt,
            graceEndsAt = expiresAt.takeIf { status == SubscriptionStatus.GRACE },
            endedAt = null,
            recoverable = purchase.subscriptionState in SUSPENDED_STATES,
        )
    }

    private fun purchaseAccountId(): Uuid? {
        val identifiers = purchase.externalAccountIdentifiers
        val expiredIdentifiers = purchase.outOfAppPurchaseContext?.expiredExternalAccountIdentifiers
        val accountId = identifiers?.obfuscatedExternalAccountId ?: expiredIdentifiers?.obfuscatedExternalAccountId
        return accountId?.let { Uuid.parseOrNull(it) }
    }

    private fun subscriptionStatus(): SubscriptionStatus {
        return when (purchase.subscriptionState) {
            "SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_CANCELED" -> SubscriptionStatus.ACTIVE
            "SUBSCRIPTION_STATE_IN_GRACE_PERIOD" -> SubscriptionStatus.GRACE
            "SUBSCRIPTION_STATE_EXPIRED", in SUSPENDED_STATES -> SubscriptionStatus.EXPIRED
            else -> error("Unknown Google Play subscription state ${purchase.subscriptionState}")
        }
    }

    private fun expiryOf(item: SubscriptionPurchaseLineItem): Instant {
        return Instant.parse(item.expiryTime)
    }

    private companion object {
        val UNPAID_STATES = setOf("SUBSCRIPTION_STATE_PENDING", "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED")
        val SUSPENDED_STATES = setOf("SUBSCRIPTION_STATE_ON_HOLD", "SUBSCRIPTION_STATE_PAUSED")
    }
}
