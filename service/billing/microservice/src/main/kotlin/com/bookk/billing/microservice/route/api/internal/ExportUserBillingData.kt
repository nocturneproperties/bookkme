package com.bookk.billing.microservice.route.api.internal

import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.billing.client.api.export.ExportUserBillingData
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.exportUserBillingData() {
    /**
     * Export a user's billing data
     *
     * Summary: Export a user's billing data
     * Description: Every subscription the user bought, as the store last reported it, and the random id their purchases name them by, never the store's purchase token. A user who never bought anything has no subscriptions. Used by the user service to build the user's personal data export
     * Tag: internal
     * Response: 200 application/x-protobuf [com.bookk.server.billing.client.api.export.BillingUserDataExport] Billing data of the user
     */
    get<Api.Internal.Export.User> { user ->
        val exportUserBillingData by application.injectScoped<ExportUserBillingData>(BillingScope)

        call.respondWith(exportUserBillingData(user.userId))
    }
}
