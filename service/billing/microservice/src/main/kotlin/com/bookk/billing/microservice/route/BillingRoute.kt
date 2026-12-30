package com.bookk.billing.microservice.route

import com.bookk.billing.microservice.route.api.getHealthCheck
import com.bookk.billing.microservice.route.api.getSubscriptionPlans
import io.ktor.server.routing.Routing

fun Routing.billingRoute() {
    getHealthCheck()
    getSubscriptionPlans()
}
