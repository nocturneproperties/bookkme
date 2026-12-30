package com.bookk.billing.domain.impl.di

import com.bookk.billing.domain.api.BILLING_SCHEMA
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named

val BillingScope: Qualifier = named(BILLING_SCHEMA)
