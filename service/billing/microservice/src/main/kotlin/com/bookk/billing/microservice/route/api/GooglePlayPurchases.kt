package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.operation.RecordGooglePlayPurchase
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.billing.microservice.route.api.model.GooglePlayPurchaseRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.post
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.recordGooglePlayPurchase() {
    authenticate {
        /**
         * Record a Google Play purchase
         *
         * Summary: Record a Google Play purchase
         * Description: Checks a subscription bought in the Android app and gives it to the caller. Send the purchase token from Play Billing, also for purchases the app finds after a start or a sign-in. Sending it again is safe and answers the current state. Buy with the purchaseAccountId from GET /api/billing/subscription as the obfuscated account id, so nobody else can claim the purchase. A purchase whose payment is pending gives nothing until it is paid. The server acknowledges the purchase to Google Play, so the app must not. After a plan change send the new token, which ends the old plan. The state comes from Google Play, so restoring an ended subscription answers 200 without an entitlement.
         * Tag: billing
         * See: docs/operations/billing/record-google-play-purchase.md
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.billing.microservice.route.api.model.GooglePlayPurchaseRequest]
         * Response: 200 application/x-protobuf [com.bookk.billing.domain.api.entity.SubscriptionOverview] The caller's subscription after the purchase
         * Response: 401 application/x-protobuf Authentication required
         * Response: 404 application/x-protobuf The caller's account was deleted
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Record a Google Play purchase errors<br>BILLING_DEMO_RESTRICTED (500001) A demo account can't use a subscription, upgrade the account first<br>BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT (500002) This purchase belongs to another BookkMe account<br>BILLING_PURCHASE_NOT_FOUND (500003) The store does not know this purchase<br>BILLING_PRODUCT_UNKNOWN (500006) No subscription plan is sold as this product<br>BILLING_PURCHASE_PENDING (500008) The payment for this purchase is still pending
         * Response: 503 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] BILLING_STORE_UNAVAILABLE (500004) The store can't be reached, try again later
         */
        post<Api.Billing.GooglePlay.Purchases> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<GooglePlayPurchaseRequest>()
            val recordGooglePlayPurchase by application.injectScoped<RecordGooglePlayPurchase>(BillingScope)

            call.respondWith(
                recordGooglePlayPurchase(
                    userId = principal.userId,
                    isDemo = principal.isDemo,
                    purchaseToken = body.purchaseToken,
                ),
            )
        }
    }
}
