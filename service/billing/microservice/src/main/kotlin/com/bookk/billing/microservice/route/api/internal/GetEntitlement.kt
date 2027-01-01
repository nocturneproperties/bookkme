package com.bookk.billing.microservice.route.api.internal

import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.microservice.route.BillingRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.getEntitlement() {
    /**
     * Get entitlement
     *
     * Summary: Get entitlement
     * Description: What a user may use now and until when. A null limit is the usual limit, and a null until has no end. A user without a subscription has no features, unless the flag subscription_required is off, then everyone has all of them.
     * Tag: internal
     * Response: 200 application/x-protobuf [com.bookk.billing.domain.api.entity.Entitlement] The user's entitlement
     */
    get<Api.Internal.Billing.Entitlement> { path ->
        val getEntitlement by application.injectScoped<GetEntitlement>(BillingScope)

        call.respondWith(getEntitlement(path.userId))
    }
}
