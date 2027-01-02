package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.operation.HandleAppStoreNotification
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.billing.microservice.route.api.model.AppStoreNotificationRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.resources.post
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.handleAppStoreNotification() {
    /**
     * Handle an App Store notification
     *
     * Summary: Handle an App Store notification
     * Description: Called by Apple when a subscription renews, fails to renew, changes, ends or is refunded (App Store Server Notifications, version 2), never by an app. It needs no sign-in, since the payload is signed by Apple. The notification only says which subscription to look at, and its state is then read from the App Store, so a repeated or late one does no harm. Any answer outside 2xx makes Apple send it again.
     * Tag: billing
     * See: docs/operations/billing/handle-app-store-notification.md
     * Body: application/json [com.bookk.billing.microservice.route.api.model.AppStoreNotificationRequest]
     * Response: 204 application/x-protobuf The notification was handled, or is about no subscription known here
     * Response: 400 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] BILLING_NOTIFICATION_INVALID (500007) This is not a notification Apple signed for this app
     * Response: 503 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] BILLING_STORE_UNAVAILABLE (500004) The store can't be reached, try again later
     */
    post<Api.Billing.AppStore.Notifications> {
        val request = AppStoreNotificationRequest.parse(call.receiveText())
        val handleAppStoreNotification by application.injectScoped<HandleAppStoreNotification>(BillingScope)

        if (request == null) {
            call.respond(HttpStatusCode.BadRequest, "Invalid request")
        } else {
            call.respondWith(handleAppStoreNotification(request.signedPayload))
        }
    }
}
