package com.bookk.billing.microservice.route

import com.bookk.billing.microservice.route.api.featureFlags
import com.bookk.billing.microservice.route.api.getHealthCheck
import com.bookk.billing.microservice.route.api.getOwnSubscription
import com.bookk.billing.microservice.route.api.getSubscriptionPlans
import com.bookk.billing.microservice.route.api.handleAppStoreNotification
import com.bookk.billing.microservice.route.api.handleGooglePlayNotification
import com.bookk.billing.microservice.route.api.internal.exportUserBillingData
import com.bookk.billing.microservice.route.api.internal.getEntitlement
import com.bookk.billing.microservice.route.api.recordAppStorePurchase
import com.bookk.billing.microservice.route.api.recordGooglePlayPurchase
import io.ktor.server.routing.Routing

fun Routing.billingRoute() {
    getHealthCheck()
    featureFlags()
    getSubscriptionPlans()
    getOwnSubscription()
    recordAppStorePurchase()
    handleAppStoreNotification()
    recordGooglePlayPurchase()
    handleGooglePlayNotification()
    getEntitlement()
    exportUserBillingData()
}
