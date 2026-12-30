package com.bookk.billing.microservice.route

import io.ktor.resources.Resource

object BillingRouting {
    @Resource("api")
    class Api {
        @Resource("/billing")
        class Billing(val parent: Api = Api()) {
            @Resource("/healthcheck")
            class HealthCheck(val parent: Billing = Billing())

            @Resource("/plans")
            class Plans(val parent: Billing = Billing())
        }
    }
}
