package com.bookk.billing.data.di

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.outbox.di.exhaustedEventDataSource
import library.outbox.di.noPersonalDataCipher
import org.koin.core.qualifier.named
import org.koin.dsl.module

fun billingDataModule() = module {
    scope(named(BILLING_SCHEMA)) {
        noPersonalDataCipher()
        exhaustedEventDataSource()
        scoped { createDatabase(schemaName = BILLING_SCHEMA) }
        scoped<TransactionManager> { ExposedTransactionManager(get()) }
    }
}
