package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.operation.RecordAppStorePurchase
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.billing.microservice.route.api.model.AppStorePurchaseRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.post
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.recordAppStorePurchase() {
    authenticate {
        /**
         * Record an App Store purchase
         *
         * Summary: Record an App Store purchase
         * Description: Checks a subscription bought in the iOS app and gives it to the caller. Send the transaction exactly as StoreKit 2 signed it (jwsRepresentation), and finish it in StoreKit only after a 200. Sending it again is safe and answers the current state. Buy with the purchaseAccountId from GET /api/billing/subscription as the appAccountToken, so nobody else can claim the purchase. The state comes from the App Store and not from the transaction, so restoring an ended subscription answers 200 without an entitlement.
         * Tag: billing
         * See: docs/operations/billing/record-app-store-purchase.md
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.billing.microservice.route.api.model.AppStorePurchaseRequest]
         * Response: 200 application/x-protobuf [com.bookk.billing.domain.api.entity.SubscriptionOverview] The caller's subscription after the purchase
         * Response: 401 application/x-protobuf Authentication required
         * Response: 404 application/x-protobuf The caller's account was deleted
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Record an App Store purchase errors<br>BILLING_DEMO_RESTRICTED (500001) A demo account can't use a subscription, upgrade the account first<br>BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT (500002) This purchase belongs to another BookkMe account<br>BILLING_PURCHASE_NOT_FOUND (500003) The store does not know this purchase<br>BILLING_PURCHASE_INVALID (500005) This is not a purchase Apple signed for this app<br>BILLING_PRODUCT_UNKNOWN (500006) No subscription plan is sold as this product
         * Response: 503 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] BILLING_STORE_UNAVAILABLE (500004) The store can't be reached, try again later
         */
        post<Api.Billing.AppStore.Purchases> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<AppStorePurchaseRequest>()
            val recordAppStorePurchase by application.injectScoped<RecordAppStorePurchase>(BillingScope)

            call.respondWith(
                recordAppStorePurchase(
                    userId = principal.userId,
                    isDemo = principal.isDemo,
                    signedTransaction = body.signedTransaction,
                ),
            )
        }
    }
}
