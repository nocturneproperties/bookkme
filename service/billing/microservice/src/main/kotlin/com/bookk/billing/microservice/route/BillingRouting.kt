package com.bookk.billing.microservice.route

import io.ktor.resources.Resource
import kotlin.uuid.Uuid

object BillingRouting {
    @Resource("api")
    class Api {
        @Resource("/internal")
        class Internal(val parent: Api = Api()) {
            @Resource("/billing")
            class Billing(val parent: Internal = Internal()) {
                @Resource("/entitlement/{userId}")
                class Entitlement(val parent: Billing = Billing(), val userId: Uuid)
            }

            @Resource("/export")
            class Export(val parent: Internal = Internal()) {
                @Resource("/billing/{userId}")
                class User(val parent: Export = Export(), val userId: Uuid)
            }
        }

        @Resource("/billing")
        class Billing(val parent: Api = Api()) {
            @Resource("/healthcheck")
            class HealthCheck(val parent: Billing = Billing())

            @Resource("/flags")
            class Flags(val parent: Billing = Billing())

            @Resource("/plans")
            class Plans(val parent: Billing = Billing())

            @Resource("/subscription")
            class Subscription(val parent: Billing = Billing())

            @Resource("/google-play")
            class GooglePlay(val parent: Billing = Billing()) {
                @Resource("/purchases")
                class Purchases(val parent: GooglePlay = GooglePlay())

                @Resource("/notifications")
                class Notifications(val parent: GooglePlay = GooglePlay())
            }

            @Resource("/app-store")
            class AppStore(val parent: Billing = Billing()) {

                @Resource("/purchases")
                class Purchases(val parent: AppStore = AppStore())

                @Resource("/notifications")
                class Notifications(val parent: AppStore = AppStore())
            }
        }
    }
}
