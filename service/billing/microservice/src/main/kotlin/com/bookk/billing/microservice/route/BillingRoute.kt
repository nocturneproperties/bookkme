package com.bookk.billing.microservice.route

import com.bookk.billing.microservice.route.api.getHealthCheck
import io.ktor.server.routing.Routing

fun Routing.billingRoute() {
    getHealthCheck()
}
