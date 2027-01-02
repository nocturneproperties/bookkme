package com.bookk.billing.domain.impl.di

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.AnnounceEndedEntitlements
import com.bookk.billing.domain.api.operation.CheckOverdueSubscriptions
import com.bookk.billing.domain.api.operation.DeleteExpiredTombstones
import com.bookk.billing.domain.api.operation.DeleteUserBillingData
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.api.operation.HandleAppStoreNotification
import com.bookk.billing.domain.api.operation.HandleGooglePlayNotification
import com.bookk.billing.domain.api.operation.RecordAppStorePurchase
import com.bookk.billing.domain.api.operation.RecordGooglePlayPurchase
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.billing.domain.impl.appstore.AppStoreServers
import com.bookk.billing.domain.impl.appstore.AppStoreSettings
import com.bookk.billing.domain.impl.appstore.AppStoreSubscriptionStore
import com.bookk.billing.domain.impl.appstore.appStoreProductSuffix
import com.bookk.billing.domain.impl.appstore.appStoreSettings
import com.bookk.billing.domain.impl.entitlement.Entitlements
import com.bookk.billing.domain.impl.event.BillingEventHandler
import com.bookk.billing.domain.impl.googleplay.GooglePlayNotifications
import com.bookk.billing.domain.impl.googleplay.GooglePlayServer
import com.bookk.billing.domain.impl.googleplay.GooglePlaySettings
import com.bookk.billing.domain.impl.googleplay.GooglePlaySubscriptionStore
import com.bookk.billing.domain.impl.googleplay.googlePlaySettings
import com.bookk.billing.domain.impl.operation.AnnounceEndedEntitlementsImpl
import com.bookk.billing.domain.impl.operation.CheckOverdueSubscriptionsImpl
import com.bookk.billing.domain.impl.operation.DeleteExpiredTombstonesImpl
import com.bookk.billing.domain.impl.operation.DeleteUserBillingDataImpl
import com.bookk.billing.domain.impl.operation.ExportUserBillingDataImpl
import com.bookk.billing.domain.impl.operation.GetEntitlementImpl
import com.bookk.billing.domain.impl.operation.GetSubscriptionImpl
import com.bookk.billing.domain.impl.operation.GetSubscriptionPlansImpl
import com.bookk.billing.domain.impl.operation.HandleAppStoreNotificationImpl
import com.bookk.billing.domain.impl.operation.HandleGooglePlayNotificationImpl
import com.bookk.billing.domain.impl.operation.RecordAppStorePurchaseImpl
import com.bookk.billing.domain.impl.operation.RecordGooglePlayPurchaseImpl
import com.bookk.billing.domain.impl.operation.RecordPurchaseImpl
import com.bookk.billing.domain.impl.operation.RefreshSubscriptionImpl
import com.bookk.billing.domain.impl.recording.PurchaseAcknowledger
import com.bookk.billing.domain.impl.recording.SubscriptionBuyers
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
import org.koin.dsl.ScopeDSL
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

val BillingScope: Qualifier = named(BILLING_SCHEMA)

fun billingDomainModule(environment: (String) -> String? = System::getenv): Module {
    val appStoreSettings = appStoreSettings(environment)
    val googlePlaySettings = googlePlaySettings(environment)
    return module {
        scope(BillingScope) {
            scoped { SubscriptionTiers.offered(appStoreProductSuffix(environment)) }
            scoped { Entitlements(get()) }
            scoped { SubscriptionStores(getAll(), Clock.System) }
            scopedOf(::SubscriptionBuyers)
            scopedOf(::PurchaseAcknowledger)
            scoped { SubscriptionRecorder(get(), get(), get(), get(), Clock.System) }
            appStoreSettings?.let { appStore(it) }
            googlePlaySettings?.let { googlePlay(it) }

            factoryOf(::GetSubscriptionPlansImpl) bind GetSubscriptionPlans::class
            scoped<GetSubscription> { GetSubscriptionImpl(get(), get(), get(), get(), get(), get(), Clock.System) }
            scoped<GetEntitlement> { GetEntitlementImpl(get(), get(), get(), get(), Clock.System) }

            factoryOf(::RecordPurchaseImpl) bind RecordPurchase::class
            scoped<RecordAppStorePurchase> { RecordAppStorePurchaseImpl(getOrNull(), get(), get(), get()) }
            factoryOf(::RecordGooglePlayPurchaseImpl) bind RecordGooglePlayPurchase::class
            scoped<HandleAppStoreNotification> { HandleAppStoreNotificationImpl(getOrNull(), get()) }
            scoped<HandleGooglePlayNotification> { HandleGooglePlayNotificationImpl(getOrNull(), get()) }
            factoryOf(::RefreshSubscriptionImpl) bind RefreshSubscription::class

            scopedOf(::BillingEventHandler) bind EventHandler::class
            factoryOf(::ExportUserBillingDataImpl) bind ExportUserBillingData::class
            factoryOf(::DeleteUserBillingDataImpl) bind DeleteUserBillingData::class

            scoped<CheckOverdueSubscriptions> { CheckOverdueSubscriptionsImpl(get(), get(), get(), Clock.System) }
            scoped<AnnounceEndedEntitlements> {
                AnnounceEndedEntitlementsImpl(get(), get(), get(), get(), get(), Clock.System)
            }
            scoped<DeleteExpiredTombstones> { DeleteExpiredTombstonesImpl(get(), get(), Clock.System) }
        }
    }
}

private fun ScopeDSL.appStore(settings: AppStoreSettings) {
    scoped { AppStoreServers(settings) }
    scoped<SubscriptionStore>(named(SubscriptionSource.APP_STORE)) { AppStoreSubscriptionStore(get(), get()) }
}

private fun ScopeDSL.googlePlay(settings: GooglePlaySettings) {
    scoped { GooglePlayServer(settings) }
    scoped { GooglePlayNotifications(settings) }
    scoped<SubscriptionStore>(named(SubscriptionSource.GOOGLE_PLAY)) { GooglePlaySubscriptionStore(get(), get()) }
}
