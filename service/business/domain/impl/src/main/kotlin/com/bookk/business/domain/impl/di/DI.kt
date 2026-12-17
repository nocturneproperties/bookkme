package com.bookk.business.domain.impl.di

import com.bookk.business.domain.api.BUSINESS_SCHEMA
import com.bookk.business.domain.api.BUSINESS_SERVICE_NAME
import com.bookk.business.domain.api.appointment.operation.GetAppointmentBookingContext
import com.bookk.business.domain.api.appointment.operation.GetAppointmentRescheduleContext
import com.bookk.business.domain.api.appointment.operation.GetStaffBookingContext
import com.bookk.business.domain.api.business.operation.CreateBusiness
import com.bookk.business.domain.api.business.operation.DeleteBusiness
import com.bookk.business.domain.api.business.operation.DeleteBusinessLogo
import com.bookk.business.domain.api.business.operation.DeletePastScheduleDays
import com.bookk.business.domain.api.business.operation.DeleteReleasedBusinessLinks
import com.bookk.business.domain.api.business.operation.EndBusinessDemo
import com.bookk.business.domain.api.business.operation.GetBusinessById
import com.bookk.business.domain.api.business.operation.GetBusinessDetails
import com.bookk.business.domain.api.business.operation.GetBusinessLink
import com.bookk.business.domain.api.business.operation.GetBusinessLogo
import com.bookk.business.domain.api.business.operation.GetBusinessPermission
import com.bookk.business.domain.api.business.operation.GetBusinessesByIds
import com.bookk.business.domain.api.business.operation.GetDashboardBusiness
import com.bookk.business.domain.api.business.operation.GetUserBusinesses
import com.bookk.business.domain.api.business.operation.ReportOnboardingStages
import com.bookk.business.domain.api.business.operation.ResolveBusinessLink
import com.bookk.business.domain.api.business.operation.SeedDemoBusiness
import com.bookk.business.domain.api.business.operation.SetBusinessLink
import com.bookk.business.domain.api.business.operation.SetBusinessLogo
import com.bookk.business.domain.api.business.operation.SetDashboardBusiness
import com.bookk.business.domain.api.business.operation.UpdateBusiness
import com.bookk.business.domain.api.client.operation.CreateClient
import com.bookk.business.domain.api.client.operation.DeleteClient
import com.bookk.business.domain.api.client.operation.DeleteInactiveClients
import com.bookk.business.domain.api.client.operation.GetClient
import com.bookk.business.domain.api.client.operation.GetClientAnalytics
import com.bookk.business.domain.api.client.operation.GetClients
import com.bookk.business.domain.api.client.operation.GetClientsByIds
import com.bookk.business.domain.api.client.operation.ImportClients
import com.bookk.business.domain.api.client.operation.RecordClientVisit
import com.bookk.business.domain.api.client.operation.UpdateClient
import com.bookk.business.domain.api.employee.operation.CreateEmployeeInvitation
import com.bookk.business.domain.api.employee.operation.DeleteProcessedEmployeeInvitations
import com.bookk.business.domain.api.employee.operation.ExpireEmployeeInvitations
import com.bookk.business.domain.api.employee.operation.GetBookableEmployees
import com.bookk.business.domain.api.employee.operation.GetEmployee
import com.bookk.business.domain.api.employee.operation.GetEmployeeInvitations
import com.bookk.business.domain.api.employee.operation.GetEmployees
import com.bookk.business.domain.api.employee.operation.GetOwnedBusinessMemberIds
import com.bookk.business.domain.api.employee.operation.JoinBusiness
import com.bookk.business.domain.api.employee.operation.RevokeEmployeeInvitation
import com.bookk.business.domain.api.employee.operation.SetEmployeePermissions
import com.bookk.business.domain.api.employee.operation.SetEmployeeSuspension
import com.bookk.business.domain.api.employee.operation.UpdateEmployee
import com.bookk.business.domain.api.employee.operation.UpdateEmployeeDeparture
import com.bookk.business.domain.api.erasure.operation.DeleteExpiredErasureRecords
import com.bookk.business.domain.api.erasure.operation.ReapplyClientErasures
import com.bookk.business.domain.api.export.DownloadBusinessDataExport
import com.bookk.business.domain.api.export.ExportUserBusinessData
import com.bookk.business.domain.api.export.GetBusinessDataExport
import com.bookk.business.domain.api.export.StartBusinessDataExport
import com.bookk.business.domain.api.service.operation.CreateService
import com.bookk.business.domain.api.service.operation.CreateServiceGroup
import com.bookk.business.domain.api.service.operation.DeleteService
import com.bookk.business.domain.api.service.operation.DeleteServiceGroup
import com.bookk.business.domain.api.service.operation.GetServiceGroups
import com.bookk.business.domain.api.service.operation.GetServices
import com.bookk.business.domain.api.service.operation.GetServicesByIds
import com.bookk.business.domain.api.service.operation.IssueServiceQuote
import com.bookk.business.domain.api.service.operation.UpdateService
import com.bookk.business.domain.api.service.operation.UpdateServiceGroup
import com.bookk.business.domain.api.user.operation.DeleteUserBusinessData
import com.bookk.business.domain.api.user.operation.SyncUserProfile
import com.bookk.business.domain.impl.event.BusinessEventHandlerImpl
import com.bookk.business.domain.impl.export.BusinessDataExportAssembler
import com.bookk.business.domain.impl.operation.appointment.GetAppointmentBookingContextImpl
import com.bookk.business.domain.impl.operation.appointment.GetAppointmentRescheduleContextImpl
import com.bookk.business.domain.impl.operation.appointment.GetStaffBookingContextImpl
import com.bookk.business.domain.impl.operation.business.BusinessFounder
import com.bookk.business.domain.impl.operation.business.CreateBusinessImpl
import com.bookk.business.domain.impl.operation.business.DeleteBusinessImpl
import com.bookk.business.domain.impl.operation.business.DeleteBusinessLogoImpl
import com.bookk.business.domain.impl.operation.business.DeletePastScheduleDaysImpl
import com.bookk.business.domain.impl.operation.business.DeleteReleasedBusinessLinksImpl
import com.bookk.business.domain.impl.operation.business.EndBusinessDemoImpl
import com.bookk.business.domain.impl.operation.business.GetBusinessByIdImpl
import com.bookk.business.domain.impl.operation.business.GetBusinessDetailsImpl
import com.bookk.business.domain.impl.operation.business.GetBusinessLinkImpl
import com.bookk.business.domain.impl.operation.business.GetBusinessLogoImpl
import com.bookk.business.domain.impl.operation.business.GetBusinessPermissionImpl
import com.bookk.business.domain.impl.operation.business.GetBusinessesByIdsImpl
import com.bookk.business.domain.impl.operation.business.GetDashboardBusinessImpl
import com.bookk.business.domain.impl.operation.business.GetUserBusinessesImpl
import com.bookk.business.domain.impl.operation.business.ReportOnboardingStagesImpl
import com.bookk.business.domain.impl.operation.business.ResolveBusinessLinkImpl
import com.bookk.business.domain.impl.operation.business.SetBusinessLinkImpl
import com.bookk.business.domain.impl.operation.business.SetBusinessLogoImpl
import com.bookk.business.domain.impl.operation.business.SetDashboardBusinessImpl
import com.bookk.business.domain.impl.operation.business.UpdateBusinessImpl
import com.bookk.business.domain.impl.operation.client.CreateClientImpl
import com.bookk.business.domain.impl.operation.client.DeleteClientImpl
import com.bookk.business.domain.impl.operation.client.DeleteInactiveClientsImpl
import com.bookk.business.domain.impl.operation.client.GetClientAnalyticsImpl
import com.bookk.business.domain.impl.operation.client.GetClientImpl
import com.bookk.business.domain.impl.operation.client.GetClientsByIdsImpl
import com.bookk.business.domain.impl.operation.client.GetClientsImpl
import com.bookk.business.domain.impl.operation.client.ImportClientsImpl
import com.bookk.business.domain.impl.operation.client.RecordClientVisitImpl
import com.bookk.business.domain.impl.operation.client.UpdateClientImpl
import com.bookk.business.domain.impl.operation.demo.SeedDemoBusinessImpl
import com.bookk.business.domain.impl.operation.employee.CreateEmployeeInvitationImpl
import com.bookk.business.domain.impl.operation.employee.DeleteProcessedEmployeeInvitationsImpl
import com.bookk.business.domain.impl.operation.employee.ExpireEmployeeInvitationsImpl
import com.bookk.business.domain.impl.operation.employee.GetBookableEmployeesImpl
import com.bookk.business.domain.impl.operation.employee.GetEmployeeImpl
import com.bookk.business.domain.impl.operation.employee.GetEmployeeInvitationsImpl
import com.bookk.business.domain.impl.operation.employee.GetEmployeesImpl
import com.bookk.business.domain.impl.operation.employee.GetOwnedBusinessMemberIdsImpl
import com.bookk.business.domain.impl.operation.employee.JoinBusinessImpl
import com.bookk.business.domain.impl.operation.employee.RevokeEmployeeInvitationImpl
import com.bookk.business.domain.impl.operation.employee.SetEmployeePermissionsImpl
import com.bookk.business.domain.impl.operation.employee.SetEmployeeSuspensionImpl
import com.bookk.business.domain.impl.operation.employee.UpdateEmployeeDepartureImpl
import com.bookk.business.domain.impl.operation.employee.UpdateEmployeeImpl
import com.bookk.business.domain.impl.operation.erasure.DeleteExpiredErasureRecordsImpl
import com.bookk.business.domain.impl.operation.erasure.ReapplyClientErasuresImpl
import com.bookk.business.domain.impl.operation.export.DownloadBusinessDataExportImpl
import com.bookk.business.domain.impl.operation.export.ExportUserBusinessDataImpl
import com.bookk.business.domain.impl.operation.export.GetBusinessDataExportImpl
import com.bookk.business.domain.impl.operation.export.StartBusinessDataExportImpl
import com.bookk.business.domain.impl.operation.service.CreateServiceGroupImpl
import com.bookk.business.domain.impl.operation.service.CreateServiceImpl
import com.bookk.business.domain.impl.operation.service.DeleteServiceGroupImpl
import com.bookk.business.domain.impl.operation.service.DeleteServiceImpl
import com.bookk.business.domain.impl.operation.service.GetServiceGroupsImpl
import com.bookk.business.domain.impl.operation.service.GetServicesByIdsImpl
import com.bookk.business.domain.impl.operation.service.GetServicesImpl
import com.bookk.business.domain.impl.operation.service.IssueQuoteImpl
import com.bookk.business.domain.impl.operation.service.UpdateServiceGroupImpl
import com.bookk.business.domain.impl.operation.service.UpdateServiceImpl
import com.bookk.business.domain.impl.operation.user.DeleteUserBusinessDataImpl
import com.bookk.business.domain.impl.operation.user.SyncUserProfileImpl
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.server.appointments.client.di.appointmentsClientModule
import com.bookk.server.auth.client.di.authClientModule
import com.bookk.server.business.client.api.onboarding.OnboardingStageGauges
import com.bookk.server.user.client.di.userClientModule
import library.export.DataExportAssembler
import org.koin.core.module.dsl.scopedOf
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

val BusinessScope: Qualifier = named(BUSINESS_SCHEMA)

fun businessDomainModule() = module {
    includes(
        userClientModule(BusinessScope, BUSINESS_SERVICE_NAME),
        appointmentsClientModule(BusinessScope, BUSINESS_SERVICE_NAME),
        authClientModule(BusinessScope, BUSINESS_SERVICE_NAME),
    )
    scope(BusinessScope) {
        scopedOf(::GetBusinessByIdImpl) bind GetBusinessById::class
        scopedOf(::GetBusinessesByIdsImpl) bind GetBusinessesByIds::class
        scopedOf(::GetBusinessDetailsImpl) bind GetBusinessDetails::class
        scopedOf(::BusinessFounder)
        scopedOf(::CreateBusinessImpl) bind CreateBusiness::class
        scopedOf(::EndBusinessDemoImpl) bind EndBusinessDemo::class
        scopedOf(::SeedDemoBusinessImpl) bind SeedDemoBusiness::class
        scopedOf(::DeleteBusinessImpl) bind DeleteBusiness::class
        scopedOf(::GetBusinessPermissionImpl) bind GetBusinessPermission::class
        scopedOf(::GetDashboardBusinessImpl) bind GetDashboardBusiness::class
        scopedOf(::SetDashboardBusinessImpl) bind SetDashboardBusiness::class
        scoped<UpdateBusiness> { UpdateBusinessImpl(get(), get(), get(), get(), get(), get(), Clock.System) }
        scopedOf(::GetUserBusinessesImpl) bind GetUserBusinesses::class
        scopedOf(::DeletePastScheduleDaysImpl) bind DeletePastScheduleDays::class
        scoped<SetBusinessLink> { SetBusinessLinkImpl(get(), get(), get(), Clock.System) }
        scopedOf(::GetBusinessLinkImpl) bind GetBusinessLink::class
        scopedOf(::SetBusinessLogoImpl) bind SetBusinessLogo::class
        scopedOf(::DeleteBusinessLogoImpl) bind DeleteBusinessLogo::class
        scopedOf(::GetBusinessLogoImpl) bind GetBusinessLogo::class
        scoped<ResolveBusinessLink> { ResolveBusinessLinkImpl(get(), get(), Clock.System) }
        scoped<DeleteReleasedBusinessLinks> { DeleteReleasedBusinessLinksImpl(get(), get(), Clock.System) }
        scoped { OnboardingStageGauges(get()) }
        scopedOf(::ReportOnboardingStagesImpl) bind ReportOnboardingStages::class
        scopedOf(::BusinessEventHandlerImpl) bind EventHandler::class
        scopedOf(::CreateClientImpl) bind CreateClient::class
        scopedOf(::ImportClientsImpl) bind ImportClients::class
        scopedOf(::GetClientImpl) bind GetClient::class
        scopedOf(::GetClientsByIdsImpl) bind GetClientsByIds::class
        scopedOf(::GetClientAnalyticsImpl) bind GetClientAnalytics::class
        scopedOf(::GetClientsImpl) bind GetClients::class
        scopedOf(::GetOwnedBusinessMemberIdsImpl) bind GetOwnedBusinessMemberIds::class
        scopedOf(::DeleteClientImpl) bind DeleteClient::class
        scopedOf(::ExportUserBusinessDataImpl) bind ExportUserBusinessData::class
        scopedOf(::StartBusinessDataExportImpl) bind StartBusinessDataExport::class
        scopedOf(::GetBusinessDataExportImpl) bind GetBusinessDataExport::class
        scopedOf(::DownloadBusinessDataExportImpl) bind DownloadBusinessDataExport::class
        scoped<DataExportAssembler> {
            BusinessDataExportAssembler(get(), get(), get(), get(), get(), get(), get(), Clock.System)
        }
        scopedOf(::DeleteInactiveClientsImpl) bind DeleteInactiveClients::class
        scopedOf(::ReapplyClientErasuresImpl) bind ReapplyClientErasures::class
        scopedOf(::DeleteExpiredErasureRecordsImpl) bind DeleteExpiredErasureRecords::class
        scopedOf(::RecordClientVisitImpl) bind RecordClientVisit::class
        scopedOf(::UpdateClientImpl) bind UpdateClient::class
        scopedOf(::SyncUserProfileImpl) bind SyncUserProfile::class
        scopedOf(::DeleteUserBusinessDataImpl) bind DeleteUserBusinessData::class
        scopedOf(::CreateServiceImpl) bind CreateService::class
        scopedOf(::DeleteServiceGroupImpl) bind DeleteServiceGroup::class
        scopedOf(::CreateServiceGroupImpl) bind CreateServiceGroup::class
        scopedOf(::UpdateServiceGroupImpl) bind UpdateServiceGroup::class
        scopedOf(::DeleteServiceImpl) bind DeleteService::class
        scopedOf(::UpdateServiceImpl) bind UpdateService::class
        scopedOf(::GetServicesImpl) bind GetServices::class
        scopedOf(::GetServicesByIdsImpl) bind GetServicesByIds::class
        scopedOf(::GetServiceGroupsImpl) bind GetServiceGroups::class
        scopedOf(::IssueQuoteImpl) bind IssueServiceQuote::class
        scopedOf(::CreateEmployeeInvitationImpl) bind CreateEmployeeInvitation::class
        scopedOf(::JoinBusinessImpl) bind JoinBusiness::class
        scopedOf(::GetEmployeeInvitationsImpl) bind GetEmployeeInvitations::class
        scopedOf(::GetEmployeeImpl) bind GetEmployee::class
        scopedOf(::GetEmployeesImpl) bind GetEmployees::class
        scopedOf(::GetBookableEmployeesImpl) bind GetBookableEmployees::class
        scoped<UpdateEmployee> { UpdateEmployeeImpl(get(), get(), get(), get(), Clock.System) }
        scopedOf(::SetEmployeePermissionsImpl) bind SetEmployeePermissions::class
        scopedOf(::SetEmployeeSuspensionImpl) bind SetEmployeeSuspension::class
        scopedOf(::UpdateEmployeeDepartureImpl) bind UpdateEmployeeDeparture::class
        scopedOf(::RevokeEmployeeInvitationImpl) bind RevokeEmployeeInvitation::class
        scopedOf(::ExpireEmployeeInvitationsImpl) bind ExpireEmployeeInvitations::class
        scopedOf(::DeleteProcessedEmployeeInvitationsImpl) bind DeleteProcessedEmployeeInvitations::class
        scopedOf(::GetAppointmentBookingContextImpl) bind GetAppointmentBookingContext::class
        scopedOf(::GetStaffBookingContextImpl) bind GetStaffBookingContext::class
        scopedOf(::GetAppointmentRescheduleContextImpl) bind GetAppointmentRescheduleContext::class
    }
}
