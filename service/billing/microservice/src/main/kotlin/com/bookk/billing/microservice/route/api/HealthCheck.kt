package com.bookk.billing.microservice.route.api

import com.bookk.billing.microservice.route.BillingRouting.Api
import io.ktor.http.HttpStatusCode
import io.ktor.server.resources.get
import io.ktor.server.response.respond
import io.ktor.server.routing.Route

internal fun Route.getHealthCheck() {
    /**
     * Summary: Health check
     * Description: Check service health
     * Tag: billing
     * Response: 200 Service is alive
     */
    get<Api.Billing.HealthCheck> {
        call.respond(HttpStatusCode.OK)
    }
}
