package com.bookk.billing.domain.impl.di

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.impl.BillingSettings
import com.bookk.billing.domain.impl.operation.GetSubscriptionPlansImpl
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val BillingScope: Qualifier = named(BILLING_SCHEMA)

fun billingDomainModule(): Module {
    return module {
        scope(BillingScope) {
            scoped { BillingSettings(connectedSources = emptySet()) }
            scoped { SubscriptionTiers.OFFERED }
            factoryOf(::GetSubscriptionPlansImpl) bind GetSubscriptionPlans::class
        }
    }
}
