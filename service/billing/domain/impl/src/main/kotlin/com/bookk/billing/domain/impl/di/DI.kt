package com.bookk.billing.domain.impl.di

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.impl.BillingSettings
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.operation.GetEntitlementImpl
import com.bookk.billing.domain.impl.operation.GetSubscriptionImpl
import com.bookk.billing.domain.impl.operation.GetSubscriptionPlansImpl
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

val BillingScope: Qualifier = named(BILLING_SCHEMA)

fun billingDomainModule(): Module {
    return module {
        scope(BillingScope) {
            scoped { BillingSettings(connectedSources = emptySet()) }
            scoped { SubscriptionTiers.OFFERED }
            scoped { Entitlements(get()) }
            scoped<GetEntitlement> { GetEntitlementImpl(get(), get(), get(), get(), Clock.System) }
            scoped<GetSubscription> { GetSubscriptionImpl(get(), get(), get(), get(), get(), Clock.System) }
            factoryOf(::GetSubscriptionPlansImpl) bind GetSubscriptionPlans::class
        }
    }
}
