package com.bookk.server.billing.client.di

import com.bookk.core.client.internalHttpClient
import com.bookk.server.billing.client.api.export.ExportUserBillingData
import com.bookk.server.billing.client.impl.ExportUserBillingDataClientImpl
import org.koin.core.module.Module
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.module

private const val BILLING_HTTP_CLIENT = "billingHttpClient"

fun billingClientModule(qualifier: Qualifier, clientTag: String): Module {
    return module {
        scope(qualifier) {
            scoped(named(BILLING_HTTP_CLIENT)) {
                internalHttpClient("APPLICATION_BILLING_SERVICE_HOSTNAME", clientTag)
            }
            scoped<ExportUserBillingData> {
                ExportUserBillingDataClientImpl(get(named(BILLING_HTTP_CLIENT)))
            }
        }
    }
}
