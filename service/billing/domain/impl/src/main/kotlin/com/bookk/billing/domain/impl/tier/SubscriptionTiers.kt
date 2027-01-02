package com.bookk.billing.domain.impl.tier

import com.bookk.billing.domain.api.entity.AppStoreProducts
import com.bookk.billing.domain.api.entity.Benefits
import com.bookk.billing.domain.api.entity.GooglePlayProducts
import com.bookk.billing.domain.api.entity.SubscriptionFeatures.ONLINE_BOOKING
import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionTier
import org.slf4j.LoggerFactory

private val subscriptionTiersLogger = LoggerFactory.getLogger(SubscriptionTiers::class.java)

internal class SubscriptionTiers(private val tiers: List<SubscriptionTier>) {

    fun smallestFirst(): List<SubscriptionTier> {
        return tiers.sortedBy { it.order }
    }

    fun getByIdOrLargestIfUnknown(id: String): SubscriptionTier {
        return tiers.find { it.id == id } ?: largestInsteadOf(id)
    }

    fun findAppStoreProduct(productId: String): SubscriptionProduct? {
        val product = tiers.firstNotNullOfOrNull { tier ->
            when (productId) {
                tier.appStore.monthlyProductId -> SubscriptionProduct(tier.id, SubscriptionPeriod.MONTHLY)
                tier.appStore.yearlyProductId -> SubscriptionProduct(tier.id, SubscriptionPeriod.YEARLY)
                else -> null
            }
        }
        if (product == null) subscriptionTiersLogger.error("No tier is sold in the App Store as $productId")
        return product
    }

    fun findGooglePlayProduct(productId: String, basePlanId: String): SubscriptionProduct? {
        val tier = tiers.find { it.googlePlay.productId == productId }
        val period = when (basePlanId) {
            tier?.googlePlay?.monthlyBasePlanId -> SubscriptionPeriod.MONTHLY
            tier?.googlePlay?.yearlyBasePlanId -> SubscriptionPeriod.YEARLY
            else -> null
        }
        if (tier == null || period == null) {
            subscriptionTiersLogger.error(
                "No tier is sold in Google Play as $productId with the base plan $basePlanId",
            )
            return null
        }
        return SubscriptionProduct(tier.id, period)
    }

    private fun largestInsteadOf(unknownId: String): SubscriptionTier {
        subscriptionTiersLogger.error("Unknown subscription tier $unknownId, its owner gets the largest known tier")
        return tiers.maxBy { it.order }
    }

    companion object {
        fun offered(productSuffix: String = ""): SubscriptionTiers {
            return SubscriptionTiers(
                listOf(
                    SubscriptionTier(
                        id = "solo",
                        order = 1,
                        benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 1, maxEmployees = 1),
                        appStore = appStoreProducts("online_booking_one$productSuffix"),
                        googlePlay = googlePlayProducts("online_booking_one$productSuffix"),
                    ),
                    SubscriptionTier(
                        id = "salon",
                        order = 2,
                        benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 1, maxEmployees = null),
                        appStore = appStoreProducts("online_booking_salon$productSuffix"),
                        googlePlay = googlePlayProducts("online_booking_salon$productSuffix"),
                    ),
                    SubscriptionTier(
                        id = "plus",
                        order = 3,
                        benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 3, maxEmployees = null),
                        appStore = appStoreProducts("online_booking_plus$productSuffix"),
                        googlePlay = googlePlayProducts("online_booking_plus$productSuffix"),
                    ),
                    SubscriptionTier(
                        id = "network",
                        order = 4,
                        benefits = Benefits(listOf(ONLINE_BOOKING), maxBusinesses = 20, maxEmployees = null),
                        appStore = appStoreProducts("online_booking_max$productSuffix"),
                        googlePlay = googlePlayProducts("online_booking_max$productSuffix"),
                    ),
                ),
            )
        }

        private fun appStoreProducts(product: String): AppStoreProducts {
            return AppStoreProducts(monthlyProductId = "$product.monthly", yearlyProductId = "$product.yearly")
        }

        private fun googlePlayProducts(product: String): GooglePlayProducts {
            return GooglePlayProducts(
                productId = product,
                monthlyBasePlanId = "monthly",
                yearlyBasePlanId = "yearly",
                trialOfferId = "free-trial",
            )
        }
    }
}
