package com.bookk.billing.domain.impl.tier

import com.bookk.billing.domain.api.entity.AppStoreProducts
import com.bookk.billing.domain.api.entity.Benefits
import com.bookk.billing.domain.api.entity.GooglePlayProducts
import com.bookk.billing.domain.api.entity.SubscriptionFeatures.ONLINE_BOOKING
import com.bookk.billing.domain.api.entity.SubscriptionTier
import org.slf4j.LoggerFactory

private val subscriptionTiersLogger = LoggerFactory.getLogger(SubscriptionTiers::class.java)

internal class SubscriptionTiers(tiers: List<SubscriptionTier>) {
    val ordered: List<SubscriptionTier> = tiers.sortedBy { it.order }
    private val byId: Map<String, SubscriptionTier> = tiers.associateBy { it.id }

    fun getOrLargest(id: String): SubscriptionTier {
        return byId[id] ?: largestInsteadOf(id)
    }

    private fun largestInsteadOf(unknownId: String): SubscriptionTier {
        subscriptionTiersLogger.error("Unknown subscription tier $unknownId, its owner gets the largest known tier")
        return ordered.last()
    }

    companion object {
        val OFFERED = SubscriptionTiers(
            listOf(
                SubscriptionTier(
                    id = "solo",
                    order = 1,
                    benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 1, maxEmployees = 1),
                    appStore = appStoreProducts("online_booking_one"),
                    googlePlay = googlePlayProducts("online_booking_one"),
                ),
                SubscriptionTier(
                    id = "salon",
                    order = 2,
                    benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 1, maxEmployees = null),
                    appStore = appStoreProducts("online_booking_salon"),
                    googlePlay = googlePlayProducts("online_booking_salon"),
                ),
                SubscriptionTier(
                    id = "plus",
                    order = 3,
                    benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 3, maxEmployees = null),
                    appStore = appStoreProducts("online_booking_plus"),
                    googlePlay = googlePlayProducts("online_booking_plus"),
                ),
                SubscriptionTier(
                    id = "network",
                    order = 4,
                    benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 20, maxEmployees = null),
                    appStore = appStoreProducts("online_booking_max"),
                    googlePlay = googlePlayProducts("online_booking_max"),
                ),
            ),
        )

        private fun appStoreProducts(product: String): AppStoreProducts {
            return AppStoreProducts(monthlyProductId = "$product.monthly", yearlyProductId = "$product.yearly")
        }

        private fun googlePlayProducts(product: String): GooglePlayProducts {
            return GooglePlayProducts(
                productId = product,
                monthlyBasePlanId = "monthly",
                yearlyBasePlanId = "yearly",
                trialOfferId = "trial",
            )
        }
    }
}
