package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.getOwnSubscription() {
    authenticate {
        /**
         * Get own subscription
         *
         * Summary: Get own subscription
         * Description: The caller's subscription and what it gives them. The entitlement is what counts now, with until as the moment it ends unless the store renews it. subscriptions holds every active one, the one that counts first, so with two the app can ask the owner to cancel one. When none is active it holds the one that ended last, with endedAt, or nothing. A cancelled subscription stays ACTIVE with renews false until its period ends, and GRACE means the store is retrying a failed payment until graceEndsAt. purchaseAccountId is the random id an app passes to the store when buying, so the server knows whose purchase it is. While the flag subscription_required is off, the entitlement gives everyone every feature, whatever they bought.
         * Tag: billing
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.billing.domain.api.entity.SubscriptionOverview] The caller's subscription
         * Response: 404 application/x-protobuf The caller's account was deleted
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Get own subscription errors<br>BILLING_DEMO_RESTRICTED (500001) A demo account can't use a subscription, upgrade the account first
         */
        get<Api.Billing.Subscription> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getSubscription by application.injectScoped<GetSubscription>(BillingScope)

            call.respondWith(getSubscription(userId = principal.userId, isDemo = principal.isDemo))
        }
    }
}
