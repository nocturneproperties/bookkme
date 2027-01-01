package com.bookk.billing.data.di

import com.bookk.billing.data.datasource.DeletedUserDataSourceImpl
import com.bookk.billing.data.datasource.SubscriptionDataSourceImpl
import com.bookk.billing.data.datasource.SubscriptionOwnerDataSourceImpl
import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.encryption.impl.di.blindIndex
import library.encryption.impl.di.keyWrapper
import library.featureflag.impl.di.featureFlags
import library.outbox.di.exhaustedEventDataSource
import library.outbox.di.noPersonalDataCipher
import org.koin.core.module.dsl.scopedOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

private const val SOURCE_SUBSCRIPTION_ID_PURPOSE = "source-subscription-id"

fun billingDataModule(environment: (String) -> String? = System::getenv) = module {
    scope(named(BILLING_SCHEMA)) {
        noPersonalDataCipher()
        exhaustedEventDataSource()
        featureFlags()
        blindIndex(environment)
        keyWrapper(SOURCE_SUBSCRIPTION_ID_PURPOSE, environment)
        scopedOf(::DeletedUserDataSourceImpl) bind DeletedUserDataSource::class
        scopedOf(::SubscriptionDataSourceImpl) bind SubscriptionDataSource::class
        scopedOf(::SubscriptionOwnerDataSourceImpl) bind SubscriptionOwnerDataSource::class
        scoped { createDatabase(schemaName = BILLING_SCHEMA) }
        scoped<TransactionManager> { ExposedTransactionManager(get()) }
    }
}
