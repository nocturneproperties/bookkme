package com.bookk.billing.microservice.route

import com.bookk.billing.microservice.route.api.featureFlags
import com.bookk.billing.microservice.route.api.getHealthCheck
import com.bookk.billing.microservice.route.api.getOwnSubscription
import com.bookk.billing.microservice.route.api.getSubscriptionPlans
import com.bookk.billing.microservice.route.api.internal.exportUserBillingData
import com.bookk.billing.microservice.route.api.internal.getEntitlement
import io.ktor.server.routing.Routing

fun Routing.billingRoute() {
    getHealthCheck()
    featureFlags()
    getSubscriptionPlans()
    getOwnSubscription()
    getEntitlement()
    exportUserBillingData()
}
