package com.bookk.server.billing.client.impl

import io.ktor.resources.Resource
import kotlin.uuid.Uuid

internal object BillingRouting {
    @Resource("api")
    class Api {
        @Resource("/internal")
        class Internal(val parent: Api = Api()) {
            @Resource("/export")
            class Export(val parent: Internal = Internal()) {
                @Resource("/billing/{userId}")
                class User(val parent: Export = Export(), val userId: Uuid)
            }
        }
    }
}
