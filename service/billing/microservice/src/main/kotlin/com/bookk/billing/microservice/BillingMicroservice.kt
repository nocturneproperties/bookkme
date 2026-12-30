package com.bookk.billing.microservice

import com.bookk.billing.data.di.billingDataModule
import com.bookk.billing.domain.api.BILLING_SERVICE_NAME
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.domain.impl.di.billingDomainModule
import com.bookk.billing.microservice.route.billingRoute
import com.bookk.core.data.cache.impl.di.cacheModule
import com.bookk.core.data.eventstreaming.di.embeddedEventStreamingTransportModule
import com.bookk.core.data.eventstreaming.di.eventStreamingTransportModule
import com.bookk.core.data.eventstreaming.startEventHandling
import com.bookk.core.service.di.installServiceScope
import com.bookk.core.service.installNegotiation
import com.bookk.core.service.startServer
import io.ktor.server.routing.application
import library.outbox.di.outboxModule
import org.koin.dsl.module

fun billingModule(environment: (String) -> String? = System::getenv) = module {
    includes(
        billingDataModule(environment),
        billingDomainModule(),
        cacheModule(),
        eventStreamingTransportModule(BillingScope, BILLING_SERVICE_NAME),
        outboxModule(BillingScope, BILLING_SERVICE_NAME),
    )
}

fun billingEmbeddedModule(environment: (String) -> String? = System::getenv) = module {
    includes(
        billingDataModule(environment),
        billingDomainModule(),
        cacheModule(),
        embeddedEventStreamingTransportModule(BillingScope, BILLING_SERVICE_NAME),
        outboxModule(BillingScope, BILLING_SERVICE_NAME),
    )
}

fun main() {
    startServer(diModules = listOf(billingModule())) { routing ->
        with(routing.application) {
            val scope = installServiceScope(BillingScope)
            startEventHandling(scope)
        }
        with(routing) {
            installNegotiation()
            billingRoute()
        }
    }
}
