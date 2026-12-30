package com.bookk.user.domain.impl.di

import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.notifications.client.di.notificationsClientModule
import com.bookk.server.appointments.client.di.appointmentsClientModule
import com.bookk.server.auth.client.di.authClientModule
import com.bookk.server.billing.client.di.billingClientModule
import com.bookk.server.business.client.di.businessClientModule
import com.bookk.user.domain.api.USER_SCHEMA
import com.bookk.user.domain.api.USER_SERVICE_NAME
import com.bookk.user.domain.api.operation.AcceptLegalDocuments
import com.bookk.user.domain.api.operation.AnnounceLegalDocuments
import com.bookk.user.domain.api.operation.ChangeTelegramUsername
import com.bookk.user.domain.api.operation.ChangeUserEmail
import com.bookk.user.domain.api.operation.CreateUser
import com.bookk.user.domain.api.operation.DeleteUser
import com.bookk.user.domain.api.operation.DownloadPersonalDataExport
import com.bookk.user.domain.api.operation.EditUser
import com.bookk.user.domain.api.operation.GetFounderProfile
import com.bookk.user.domain.api.operation.GetLegalDocumentStatus
import com.bookk.user.domain.api.operation.GetLegalDocuments
import com.bookk.user.domain.api.operation.GetPersonalDataExport
import com.bookk.user.domain.api.operation.GetUserByEmail
import com.bookk.user.domain.api.operation.GetUserById
import com.bookk.user.domain.api.operation.StartPersonalDataExport
import com.bookk.user.domain.api.operation.UpgradeDemoProfile
import com.bookk.user.domain.impl.event.UserEventHandler
import com.bookk.user.domain.impl.export.PersonalDataExportAssembler
import com.bookk.user.domain.impl.operation.AcceptLegalDocumentsImpl
import com.bookk.user.domain.impl.operation.AnnounceLegalDocumentsImpl
import com.bookk.user.domain.impl.operation.ChangeTelegramUsernameImpl
import com.bookk.user.domain.impl.operation.ChangeUserEmailImpl
import com.bookk.user.domain.impl.operation.CreateUserImpl
import com.bookk.user.domain.impl.operation.DeleteUserImpl
import com.bookk.user.domain.impl.operation.DownloadPersonalDataExportImpl
import com.bookk.user.domain.impl.operation.EditUserImpl
import com.bookk.user.domain.impl.operation.GetFounderProfileImpl
import com.bookk.user.domain.impl.operation.GetLegalDocumentStatusImpl
import com.bookk.user.domain.impl.operation.GetLegalDocumentsImpl
import com.bookk.user.domain.impl.operation.GetPersonalDataExportImpl
import com.bookk.user.domain.impl.operation.GetUserByEmailImpl
import com.bookk.user.domain.impl.operation.GetUserByIdImpl
import com.bookk.user.domain.impl.operation.StartPersonalDataExportImpl
import com.bookk.user.domain.impl.operation.UpgradeDemoProfileImpl
import library.export.DataExportAssembler
import org.koin.core.module.dsl.scopedOf
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

val UserScope: Qualifier = named(USER_SCHEMA)

fun userDomainModule() = module {
    includes(
        authClientModule(UserScope, USER_SERVICE_NAME),
        businessClientModule(UserScope, USER_SERVICE_NAME),
        appointmentsClientModule(UserScope, USER_SERVICE_NAME),
        notificationsClientModule(UserScope, USER_SERVICE_NAME),
        billingClientModule(UserScope, USER_SERVICE_NAME),
    )
    scope(UserScope) {
        scopedOf(::GetUserByIdImpl) bind GetUserById::class
        scopedOf(::CreateUserImpl) bind CreateUser::class
        scopedOf(::DeleteUserImpl) bind DeleteUser::class
        scopedOf(::EditUserImpl) bind EditUser::class
        scopedOf(::ChangeUserEmailImpl) bind ChangeUserEmail::class
        scopedOf(::ChangeTelegramUsernameImpl) bind ChangeTelegramUsername::class
        scopedOf(::UpgradeDemoProfileImpl) bind UpgradeDemoProfile::class
        scopedOf(::GetUserByEmailImpl) bind GetUserByEmail::class
        scopedOf(::GetUserByIdImpl) bind GetUserById::class
        scopedOf(::GetLegalDocumentsImpl) bind GetLegalDocuments::class
        scopedOf(::GetLegalDocumentStatusImpl) bind GetLegalDocumentStatus::class
        scopedOf(::GetFounderProfileImpl) bind GetFounderProfile::class
        scopedOf(::AcceptLegalDocumentsImpl) bind AcceptLegalDocuments::class
        scopedOf(::AnnounceLegalDocumentsImpl) bind AnnounceLegalDocuments::class
        scopedOf(::UserEventHandler) bind EventHandler::class
        scopedOf(::StartPersonalDataExportImpl) bind StartPersonalDataExport::class
        scopedOf(::GetPersonalDataExportImpl) bind GetPersonalDataExport::class
        scopedOf(::DownloadPersonalDataExportImpl) bind DownloadPersonalDataExport::class
        scoped<DataExportAssembler> {
            PersonalDataExportAssembler(
                get(), get(), get(), get(), get(), get(), get(), get(), get(), Clock.System,
            )
        }
    }
}
