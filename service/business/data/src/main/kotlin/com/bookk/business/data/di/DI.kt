package com.bookk.business.data.di

import com.bookk.business.data.datasource.BusinessDataExportDataSourceImpl
import com.bookk.business.data.datasource.BusinessDataSourceImpl
import com.bookk.business.data.datasource.BusinessLinkDataSourceImpl
import com.bookk.business.data.datasource.BusinessOnboardingDataSourceImpl
import com.bookk.business.data.datasource.BusinessPermissionDataSourceImpl
import com.bookk.business.data.datasource.ClientDataSourceImpl
import com.bookk.business.data.datasource.ContactCipher
import com.bookk.business.data.datasource.EmployeeDataSourceImpl
import com.bookk.business.data.datasource.EmployeeInvitationDataSourceImpl
import com.bookk.business.data.datasource.ErasedClientDataSourceImpl
import com.bookk.business.data.datasource.ServiceDataSourceImpl
import com.bookk.business.data.datasource.UserDataExportDataSourceImpl
import com.bookk.business.data.datasource.UserLimitsDataSourceImpl
import com.bookk.business.domain.api.BUSINESS_SCHEMA
import com.bookk.business.domain.api.BUSINESS_SHORT_RETENTION_SCHEMA
import com.bookk.business.domain.datasource.BusinessDataExportDataSource
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessLinkDataSource
import com.bookk.business.domain.datasource.BusinessOnboardingDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.EmployeeInvitationDataSource
import com.bookk.business.domain.datasource.ErasedClientDataSource
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.business.domain.datasource.UserDataExportDataSource
import com.bookk.business.domain.datasource.UserLimitsDataSource
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.encryption.impl.di.subjectKeys
import library.export.impl.di.dataExportModule
import library.outbox.di.exhaustedEventDataSource
import library.outbox.di.personalDataCipher
import org.koin.core.module.dsl.scopedOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

fun businessDataModule(environment: (String) -> String? = System::getenv) = module {
    includes(dataExportModule(named(BUSINESS_SCHEMA)))
    scope(named(BUSINESS_SCHEMA)) {
        subjectKeys(BUSINESS_SHORT_RETENTION_SCHEMA, environment)
        personalDataCipher()
        exhaustedEventDataSource()
        scoped<BusinessDataSource> { BusinessDataSourceImpl() }
        scoped<BusinessPermissionDataSource> { BusinessPermissionDataSourceImpl() }
        scoped<BusinessLinkDataSource> { BusinessLinkDataSourceImpl() }
        scoped<BusinessOnboardingDataSource> { BusinessOnboardingDataSourceImpl() }
        scopedOf(::ContactCipher)
        scoped<ClientDataSource> { ClientDataSourceImpl(get()) }
        scoped<ErasedClientDataSource> { ErasedClientDataSourceImpl() }
        scoped<ServiceDataSource> { ServiceDataSourceImpl() }
        scoped<UserDataExportDataSource> { UserDataExportDataSourceImpl(get()) }
        scoped<BusinessDataExportDataSource> { BusinessDataExportDataSourceImpl(get()) }
        scoped<EmployeeDataSource> { EmployeeDataSourceImpl(get()) }
        scoped<EmployeeInvitationDataSource> { EmployeeInvitationDataSourceImpl() }
        scoped<UserLimitsDataSource> { UserLimitsDataSourceImpl() }
        scoped { createDatabase(schemaName = BUSINESS_SCHEMA) }
        scoped<TransactionManager> { ExposedTransactionManager(get()) }
    }
}
