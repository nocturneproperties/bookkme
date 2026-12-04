package com.bookk.user.microservice.route.api.internal

import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.user.domain.api.operation.GetFounderProfile
import com.bookk.user.domain.impl.di.UserScope
import com.bookk.user.microservice.route.UserRouting.Api
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.getFounderProfile() {
    /**
     * Get a business founder's profile
     *
     * Summary: Get a business founder's profile
     * Description: The user's profile and whether they accepted the version in effect of every published legal document, the data processing agreement included. The business service reads it before creating a business.
     * Tag: internal
     * Response: 200 application/x-protobuf [com.bookk.user.domain.api.entity.FounderProfile] Profile and legal document acceptance
     * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] User errors<br>USER_NOT_EXIST (100001) User not found
     */
    get<Api.Internal.User.Founder> { founder ->
        val getFounderProfile by application.injectScoped<GetFounderProfile>(UserScope)
        call.respondWith(getFounderProfile(founder.id))
    }
}
