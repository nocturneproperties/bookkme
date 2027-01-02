package com.bookk.billing.domain.impl.tier

import com.bookk.billing.domain.api.entity.AppStoreProducts
import com.bookk.billing.domain.api.entity.Benefits
import com.bookk.billing.domain.api.entity.GooglePlayProducts
import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class SubscriptionTiersTest {

    @Test
    fun `should offer every tier with its benefits`() = runUnitTest {
        given()
        val tiers = SubscriptionTiers.offered()

        whenn()
        val benefits = tiers.smallestFirst().associate { it.id to it.benefits }

        then()
        val features = listOf("online_booking")
        assertEquals(
            mapOf(
                "solo" to Benefits(features, maxBusinesses = 1, maxEmployees = 1),
                "salon" to Benefits(features, maxBusinesses = 1, maxEmployees = null),
                "plus" to Benefits(features, maxBusinesses = 3, maxEmployees = null),
                "network" to Benefits(features, maxBusinesses = 20, maxEmployees = null),
            ),
            benefits,
        )
    }

    @Test
    fun `should name the products each tier is sold as in the stores`() = runUnitTest {
        given()
        val tiers = SubscriptionTiers.offered()

        whenn()
        val products = tiers.smallestFirst().associate { it.id to (it.appStore to it.googlePlay) }

        then()
        assertEquals(
            mapOf(
                "solo" to productsOf("online_booking_one"),
                "salon" to productsOf("online_booking_salon"),
                "plus" to productsOf("online_booking_plus"),
                "network" to productsOf("online_booking_max"),
            ),
            products,
        )
    }

    @Test
    fun `should order the tiers by their order and not by their place in the list`() = runUnitTest {
        given()
        val small = SubscriptionTier.stub(id = "small", order = 1)
        val large = SubscriptionTier.stub(id = "large", order = 2)

        whenn()
        val tiers = SubscriptionTiers(listOf(large, small))

        then()
        assertEquals(listOf(small, large), tiers.smallestFirst())
    }

    @Test
    fun `should treat a tier it does not know as the largest one and log it`() = runUnitTest {
        given()
        val small = SubscriptionTier.stub(id = "small", order = 1)
        val large = SubscriptionTier.stub(id = "large", order = 2)
        val tiers = SubscriptionTiers(listOf(large, small))
        val log = CapturedLog(SubscriptionTiers::class.java.name)

        whenn()
        val found = log.use { listOf("small", "large", "studio").map { id -> tiers.getByIdOrLargestIfUnknown(id) } }

        then()
        assertEquals(listOf(small, large, large), found)
        assertTrue("studio" in log.linesVisibleInProduction().single())
    }

    @Test
    fun `should find the tier and the period an App Store product stands for`() = runUnitTest {
        given()
        val tiers = SubscriptionTiers.offered()

        whenn()
        val products = listOf("online_booking_one.monthly", "online_booking_max.yearly", "online_booking_one").map {
            tiers.findAppStoreProduct(it)
        }

        then()
        assertEquals(
            listOf(
                SubscriptionProduct(tierId = "solo", period = SubscriptionPeriod.MONTHLY),
                SubscriptionProduct(tierId = "network", period = SubscriptionPeriod.YEARLY),
                null,
            ),
            products,
        )
    }

    @Test
    fun `should sell only the products with the suffix in both stores when one is set`() = runUnitTest {
        given()
        val tiers = SubscriptionTiers.offered(productSuffix = "_dev")

        whenn()
        val salon = tiers.getByIdOrLargestIfUnknown("salon")
        val found = listOf(
            tiers.findAppStoreProduct("online_booking_salon_dev.yearly"),
            tiers.findAppStoreProduct("online_booking_salon.yearly"),
            tiers.findGooglePlayProduct("online_booking_salon_dev", "yearly"),
            tiers.findGooglePlayProduct("online_booking_salon", "yearly"),
        )

        then()
        val yearlySalon = SubscriptionProduct("salon", SubscriptionPeriod.YEARLY)
        assertEquals(productsOf("online_booking_salon_dev"), salon.appStore to salon.googlePlay)
        assertEquals(listOf(yearlySalon, null, yearlySalon, null), found)
    }

    @Test
    fun `should log the App Store product no tier is sold as`() = runUnitTest {
        given()
        val tiers = SubscriptionTiers.offered()
        val log = CapturedLog(SubscriptionTiers::class.java.name)

        whenn()
        val product = log.use { tiers.findAppStoreProduct("online_booking_studio.monthly") }

        then()
        assertNull(product)
        assertTrue("online_booking_studio.monthly" in log.linesVisibleInProduction().single())
    }

    @Test
    fun `should find the tier and the period a Google Play base plan stands for`() = runUnitTest {
        given()
        val tiers = SubscriptionTiers.offered()

        whenn()
        val products = listOf(
            tiers.findGooglePlayProduct("online_booking_one", "monthly"),
            tiers.findGooglePlayProduct("online_booking_max", "yearly"),
        )

        then()
        assertEquals(
            listOf(
                SubscriptionProduct(tierId = "solo", period = SubscriptionPeriod.MONTHLY),
                SubscriptionProduct(tierId = "network", period = SubscriptionPeriod.YEARLY),
            ),
            products,
        )
    }

    @Test
    fun `should log the Google Play product or base plan no tier is sold as`() = runUnitTest {
        given()
        val tiers = SubscriptionTiers.offered()
        val log = CapturedLog(SubscriptionTiers::class.java.name)

        whenn()
        val products = log.use {
            listOf(
                tiers.findGooglePlayProduct("online_booking_studio", "monthly"),
                tiers.findGooglePlayProduct("online_booking_one", "weekly"),
            )
        }

        then()
        assertEquals(listOf(null, null), products)
        val lines = log.linesVisibleInProduction()
        assertTrue("online_booking_studio with the base plan monthly" in lines.first())
        assertTrue("online_booking_one with the base plan weekly" in lines.last())
    }

    private fun productsOf(product: String): Pair<AppStoreProducts, GooglePlayProducts> {
        return AppStoreProducts(monthlyProductId = "$product.monthly", yearlyProductId = "$product.yearly") to
            GooglePlayProducts(
                productId = product,
                monthlyBasePlanId = "monthly",
                yearlyBasePlanId = "yearly",
                trialOfferId = "free-trial",
            )
    }
}
