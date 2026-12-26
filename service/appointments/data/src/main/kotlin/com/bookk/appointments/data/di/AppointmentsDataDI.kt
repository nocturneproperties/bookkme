package com.bookk.appointments.data.di

import com.bookk.appointments.data.datasource.AppointmentAnalyticsDataSourceImpl
import com.bookk.appointments.data.datasource.AppointmentDataSourceImpl
import com.bookk.appointments.data.datasource.AppointmentPermissionDataSourceImpl
import com.bookk.appointments.data.datasource.AppointmentReminderDataSourceImpl
import com.bookk.appointments.data.datasource.AppointmentRequestDataSourceImpl
import com.bookk.appointments.data.datasource.AppointmentSettingsDataSourceImpl
import com.bookk.appointments.data.datasource.AppointmentSubscriptionDataSourceImpl
import com.bookk.appointments.data.datasource.AppointmentsOnboardingDataSourceImpl
import com.bookk.appointments.data.datasource.BookingReferenceDataSourceImpl
import com.bookk.appointments.data.datasource.ClientAppointmentStatsDataSourceImpl
import com.bookk.appointments.data.datasource.DeletedClientDataSourceImpl
import com.bookk.appointments.data.datasource.DeletedUserDataSourceImpl
import com.bookk.appointments.data.datasource.SavedBusinessDataSourceImpl
import com.bookk.appointments.data.datasource.SnapshotCipher
import com.bookk.appointments.data.datasource.UserDataExportDataSourceImpl
import com.bookk.appointments.domain.api.APPOINTMENTS_SCHEMA
import com.bookk.appointments.domain.api.APPOINTMENTS_SHORT_RETENTION_SCHEMA
import com.bookk.appointments.domain.datasource.AppointmentAnalyticsDataSource
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentReminderDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSettingsDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.AppointmentsOnboardingDataSource
import com.bookk.appointments.domain.datasource.BookingReferenceDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.appointments.domain.datasource.DeletedClientDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.appointments.domain.datasource.SavedBusinessDataSource
import com.bookk.appointments.domain.datasource.UserDataExportDataSource
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.encryption.impl.di.subjectKeys
import library.featureflag.impl.di.featureFlags
import library.outbox.di.exhaustedEventDataSource
import library.outbox.di.personalDataCipher
import org.koin.core.module.dsl.scopedOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

fun appointmentsDataModule(environment: (String) -> String? = System::getenv) = module {
    scope(named(APPOINTMENTS_SCHEMA)) {
        subjectKeys(APPOINTMENTS_SHORT_RETENTION_SCHEMA, environment)
        personalDataCipher()
        exhaustedEventDataSource()
        featureFlags()
        scopedOf(::SnapshotCipher)
        scopedOf(::AppointmentDataSourceImpl) bind AppointmentDataSource::class
        scopedOf(::UserDataExportDataSourceImpl) bind UserDataExportDataSource::class
        scopedOf(::AppointmentRequestDataSourceImpl) bind AppointmentRequestDataSource::class
        scopedOf(::BookingReferenceDataSourceImpl) bind BookingReferenceDataSource::class
        scopedOf(::AppointmentSettingsDataSourceImpl) bind AppointmentSettingsDataSource::class
        scopedOf(::AppointmentSubscriptionDataSourceImpl) bind AppointmentSubscriptionDataSource::class
        scopedOf(::AppointmentsOnboardingDataSourceImpl) bind AppointmentsOnboardingDataSource::class
        scopedOf(::AppointmentPermissionDataSourceImpl) bind AppointmentPermissionDataSource::class
        scopedOf(::DeletedUserDataSourceImpl) bind DeletedUserDataSource::class
        scopedOf(::DeletedClientDataSourceImpl) bind DeletedClientDataSource::class
        scopedOf(::SavedBusinessDataSourceImpl) bind SavedBusinessDataSource::class
        scopedOf(::AppointmentReminderDataSourceImpl) bind AppointmentReminderDataSource::class
        scopedOf(::ClientAppointmentStatsDataSourceImpl) bind ClientAppointmentStatsDataSource::class
        scopedOf(::AppointmentAnalyticsDataSourceImpl) bind AppointmentAnalyticsDataSource::class
        scoped { createDatabase(schemaName = APPOINTMENTS_SCHEMA) }
        scoped<TransactionManager> { ExposedTransactionManager(get()) }
    }
}
