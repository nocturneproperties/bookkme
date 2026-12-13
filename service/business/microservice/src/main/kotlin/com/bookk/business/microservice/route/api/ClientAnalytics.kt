package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.client.operation.GetClientAnalytics
import com.bookk.business.domain.impl.di.BusinessScope
import com.bookk.business.microservice.route.BusinessRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

fun Route.clientAnalytics() {
    authenticate {
        /**
         * Get client analytics
         *
         * Summary: Get client analytics
         * Description: Client counts for the Clients screen of the business app's analytics. from and to are local dates in the business time zone, both inclusive. newOnline counts the clients created in the period that have a BookkMe account, those who first booked online and those added by staff and taken over by an account since. newByTeam counts the clients created in the period without an account, added by staff or imported. withAccount and withoutAccount count every current client of the business, whatever the period. Clients deleted for inactivity or erased are not counted. Only the owner of the business can read it
         * Tag: analytics
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientAnalytics] Client counts
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Client analytics errors<br>BUSINESS_ANALYTICS_RANGE_INVALID (200060) The date range must not end before it starts and must lie between 1970 and 9999
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is not the owner of the business<br>BUSINESS_ANALYTICS_ACCESS_DENIED (200061) Only the owner of the business can read its client analytics
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] The business doesn't exist
         */
        get<Api.ClientAnalytics> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getClientAnalytics by application.injectScoped<GetClientAnalytics>(BusinessScope)

            call.respondWith(getClientAnalytics(principal.userId, it.businessId, it.from, it.to))
        }
    }
}
