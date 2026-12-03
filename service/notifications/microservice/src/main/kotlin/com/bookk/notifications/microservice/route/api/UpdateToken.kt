package com.bookk.notifications.microservice.route.api

import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.notifications.domain.api.DeletePushNotificationToken
import com.bookk.notifications.domain.api.UpdatePushNotificationToken
import com.bookk.notifications.domain.impl.di.NotificationsScope
import com.bookk.notifications.microservice.route.NotificationsRouting.Api
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.delete
import io.ktor.server.resources.put
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class UpdateTokenRequest(@ProtoNumber(1) val token: String)

internal fun Route.notificationToken() {
    authenticate {
        /**
         * Update push notification token
         *
         * Summary: Update push notification token
         * Description: Update the push notification token for a device
         * Tag: notification
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.notifications.microservice.route.api.UpdateTokenRequest]
         * Response: 200 application/x-protobuf [com.bookk.notifications.domain.api.entity.Device] Updated device
         * Response: 404 text/plain [kotlin.String] Device does not belong to the caller or does not exist
         * See: docs/operations/notifications/update-push-token.md
         */
        put<Api.Notification.Token> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<UpdateTokenRequest>()
            val updatePushNotificationToken by application.injectScoped<UpdatePushNotificationToken>(NotificationsScope)
            call.respondWith(updatePushNotificationToken(principal.authId, it.deviceUuid, body.token))
        }

        /**
         * Remove push notification token
         *
         * Summary: Remove push notification token
         * Description: Stop pushes to the caller's device until it sends a token again
         * Tag: notification
         * Security: jwt
         * Response: 204 application/x-protobuf Token removed, also when the device had none
         * Response: 404 text/plain [kotlin.String] Device does not belong to the caller or does not exist
         * See: docs/operations/notifications/delete-push-token.md
         */
        delete<Api.Notification.Token> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val deletePushNotificationToken by application.injectScoped<DeletePushNotificationToken>(NotificationsScope)
            call.respondWith(deletePushNotificationToken(principal.authId, it.deviceUuid))
        }
    }
}
