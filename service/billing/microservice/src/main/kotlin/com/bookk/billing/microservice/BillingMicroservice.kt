package com.bookk.billing.microservice

import com.bookk.billing.data.di.billingDataModule
import com.bookk.billing.domain.api.BILLING_SERVICE_NAME
import com.bookk.billing.domain.api.operation.AnnounceEndedEntitlements
import com.bookk.billing.domain.api.operation.CheckOverdueSubscriptions
import com.bookk.billing.domain.api.operation.DeleteExpiredTombstones
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.billing.domain.impl.di.billingDomainModule
import com.bookk.billing.microservice.route.billingRoute
import com.bookk.core.data.cache.impl.di.cacheModule
import com.bookk.core.data.eventstreaming.di.embeddedEventStreamingTransportModule
import com.bookk.core.data.eventstreaming.di.eventStreamingTransportModule
import com.bookk.core.data.eventstreaming.startEventHandling
import com.bookk.core.service.di.installServiceScope
import com.bookk.core.service.di.serviceScope
import com.bookk.core.service.installNegotiation
import com.bookk.core.service.startServer
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.routing.application
import library.outbox.di.outboxModule
import library.scheduler.Scheduler
import library.scheduler.SchedulerConfiguration
import org.koin.dsl.module
import kotlin.time.Duration.Companion.days

fun billingModule(environment: (String) -> String? = System::getenv) = module {
    includes(
        billingDataModule(environment),
        billingDomainModule(environment),
        cacheModule(),
        eventStreamingTransportModule(BillingScope, BILLING_SERVICE_NAME),
        outboxModule(BillingScope, BILLING_SERVICE_NAME),
    )
}

fun billingEmbeddedModule(environment: (String) -> String? = System::getenv) = module {
    includes(
        billingDataModule(environment),
        billingDomainModule(environment),
        cacheModule(),
        embeddedEventStreamingTransportModule(BillingScope, BILLING_SERVICE_NAME),
        outboxModule(BillingScope, BILLING_SERVICE_NAME),
    )
}

fun main() {
    startServer(diModules = listOf(billingModule())) { routing ->
        with(routing.application) {
            val scope = installServiceScope(BillingScope)
            install(Scheduler) { registerBillingJobs(this) }
            startEventHandling(scope)
        }
        with(routing) {
            installNegotiation()
            billingRoute()
        }
    }
}

fun Application.registerBillingJobs(scheduler: SchedulerConfiguration) {
    val scope = requireNotNull(serviceScope(BillingScope))
    scheduler.job("$BILLING_SERVICE_NAME-checkOverdueSubscriptions", interval = 1.days) {
        scope.get<CheckOverdueSubscriptions>().invoke().getOrThrow()
    }
    scheduler.job("$BILLING_SERVICE_NAME-announceEndedEntitlements", interval = 1.days) {
        scope.get<AnnounceEndedEntitlements>().invoke().getOrThrow()
    }
    scheduler.job("$BILLING_SERVICE_NAME-deleteExpiredTombstones", interval = 1.days) {
        scope.get<DeleteExpiredTombstones>().invoke().getOrThrow()
    }
}
