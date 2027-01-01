package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.getSubscriptionPlans() {
    /**
     * Get subscription plans
     *
     * Summary: Get subscription plans
     * Description: The tiers an owner can subscribe to, from the smallest to the largest, readable before signing in. Prices come from the stores. An app offers them only while the flag subscription_required from GET /api/billing/flags is on. A tier's benefits are what it gives the owner, and without maxEmployees only the usual limit on employees applies. An app skips a feature name it doesn't know.
     * Tag: billing
     * Response: 200 application/x-protobuf [com.bookk.billing.domain.api.entity.SubscriptionPlans] Subscription plans
     */
    get<Api.Billing.Plans> {
        val getSubscriptionPlans by application.injectScoped<GetSubscriptionPlans>(BillingScope)

        call.respondWith(getSubscriptionPlans())
    }
}
