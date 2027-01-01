package com.bookk.billing.domain.impl.di

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.api.operation.AnnounceEndedEntitlements
import com.bookk.billing.domain.api.operation.CheckOverdueSubscriptions
import com.bookk.billing.domain.api.operation.DeleteExpiredTombstones
import com.bookk.billing.domain.api.operation.DeleteUserBillingData
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.event.BillingEventHandler
import com.bookk.billing.domain.impl.operation.AnnounceEndedEntitlementsImpl
import com.bookk.billing.domain.impl.operation.CheckOverdueSubscriptionsImpl
import com.bookk.billing.domain.impl.operation.DeleteExpiredTombstonesImpl
import com.bookk.billing.domain.impl.operation.DeleteUserBillingDataImpl
import com.bookk.billing.domain.impl.operation.ExportUserBillingDataImpl
import com.bookk.billing.domain.impl.operation.GetEntitlementImpl
import com.bookk.billing.domain.impl.operation.GetSubscriptionImpl
import com.bookk.billing.domain.impl.operation.GetSubscriptionPlansImpl
import com.bookk.billing.domain.impl.operation.RecordPurchaseImpl
import com.bookk.billing.domain.impl.operation.RefreshSubscriptionImpl
import com.bookk.billing.domain.impl.recording.SubscriptionRecorder
import com.bookk.billing.domain.impl.store.SubscriptionStores
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.server.billing.client.api.export.ExportUserBillingData
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.scopedOf
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

val BillingScope: Qualifier = named(BILLING_SCHEMA)

fun billingDomainModule(): Module {
    return module {
        scope(BillingScope) {
            scoped { SubscriptionStores(getAll(), Clock.System) }
            scoped { SubscriptionTiers.OFFERED }
            scoped { Entitlements(get()) }
            scoped { SubscriptionRecorder(get(), get(), get(), get(), Clock.System) }
            scoped<GetEntitlement> { GetEntitlementImpl(get(), get(), get(), get(), Clock.System) }
            scoped<GetSubscription> { GetSubscriptionImpl(get(), get(), get(), get(), get(), get(), Clock.System) }
            factoryOf(::GetSubscriptionPlansImpl) bind GetSubscriptionPlans::class
            factoryOf(::RecordPurchaseImpl) bind RecordPurchase::class
            factoryOf(::RefreshSubscriptionImpl) bind RefreshSubscription::class
            factoryOf(::DeleteUserBillingDataImpl) bind DeleteUserBillingData::class
            factoryOf(::ExportUserBillingDataImpl) bind ExportUserBillingData::class
            scoped<DeleteExpiredTombstones> { DeleteExpiredTombstonesImpl(get(), get(), Clock.System) }
            scopedOf(::BillingEventHandler) bind EventHandler::class
            scoped<CheckOverdueSubscriptions> {
                CheckOverdueSubscriptionsImpl(get(), get(), get(), Clock.System)
            }
            scoped<AnnounceEndedEntitlements> {
                AnnounceEndedEntitlementsImpl(get(), get(), get(), get(), get(), Clock.System)
            }
        }
    }
}
