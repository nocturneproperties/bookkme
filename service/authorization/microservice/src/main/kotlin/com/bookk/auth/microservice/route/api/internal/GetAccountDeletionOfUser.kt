package com.bookk.auth.microservice.route.api.internal

import com.bookk.auth.domain.impl.di.AuthScope
import com.bookk.auth.microservice.route.AuthRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.deletion.GetAccountDeletion
import io.ktor.server.resources.get
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

internal fun Route.getAccountDeletionOfUser() {
    /**
     * Read a user's scheduled account deletion
     *
     * Summary: Read a user's scheduled account deletion
     * Description: The date the user's account is erased on, empty when no deletion is scheduled. Used by the business service to refuse joining a business while the account is being deleted
     * Tag: internal
     * Response: 200 application/x-protobuf [com.bookk.server.auth.client.deletion.AccountDeletionStatus] Scheduled deletion date, empty when none is scheduled
     */
    get<Api.Internal.AccountDeletion> { deletion ->
        val getAccountDeletion by application.injectScoped<GetAccountDeletion>(AuthScope)
        call.respondWith(getAccountDeletion(deletion.userId))
    }
}
