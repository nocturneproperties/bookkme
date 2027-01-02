package com.bookk.billing.microservice.route.api

import com.bookk.billing.domain.api.operation.HandleGooglePlayNotification
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.billing.microservice.route.api.model.GooglePlayNotificationRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.authorization
import io.ktor.server.request.receiveText
import io.ktor.server.resources.post
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.handleGooglePlayNotification() {
    /**
     * Handle a Google Play notification
     *
     * Summary: Handle a Google Play notification
     * Description: Called by Google Cloud Pub/Sub when a subscription renews, fails to renew, changes, pauses, ends or is refunded (real-time developer notifications), never by an app. Instead of a sign-in it carries a token signed by Google in the Authorization header, issued to the configured service account with the package name as its audience. The notification only says which subscription to look at, and its state is then read from Google Play, so a repeated or late one does no harm. Any answer outside 2xx makes Google send it again.
     * Tag: billing
     * See: docs/operations/billing/handle-google-play-notification.md
     * Body: application/json [com.bookk.billing.microservice.route.api.model.GooglePlayNotificationRequest]
     * Response: 204 application/x-protobuf The notification was handled, or is about no subscription known here
     * Response: 400 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] BILLING_NOTIFICATION_INVALID (500007) This is not a notification Google sent to this server
     * Response: 503 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] BILLING_STORE_UNAVAILABLE (500004) The store can't be reached, try again later
     */
    post<Api.Billing.GooglePlay.Notifications> {
        val request = GooglePlayNotificationRequest.parse(call.receiveText())
        val pushToken = call.request.authorization().orEmpty().removePrefix("Bearer ")
        val handleGooglePlayNotification by application.injectScoped<HandleGooglePlayNotification>(BillingScope)

        if (request == null) {
            call.respond(HttpStatusCode.BadRequest, "Invalid request")
        } else {
            call.respondWith(handleGooglePlayNotification(pushToken, request.message.data))
        }
    }
}
