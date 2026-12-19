package com.bookk.appointments.domain.impl.di

import com.bookk.appointments.domain.api.APPOINTMENTS_SCHEMA
import com.bookk.appointments.domain.api.operation.CancelAppointment
import com.bookk.appointments.domain.api.operation.CompleteAppointment
import com.bookk.appointments.domain.api.operation.CreateAppointment
import com.bookk.appointments.domain.api.operation.CreateAppointmentRequest
import com.bookk.appointments.domain.api.operation.CreateInstantAppointment
import com.bookk.appointments.domain.api.operation.DeclineAppointmentRequest
import com.bookk.appointments.domain.api.operation.DeleteBusinessAppointmentData
import com.bookk.appointments.domain.api.operation.DeleteClientAppointmentData
import com.bookk.appointments.domain.api.operation.DeleteExpiredRequests
import com.bookk.appointments.domain.api.operation.DeleteExpiredTombstones
import com.bookk.appointments.domain.api.operation.DeleteOutdatedRequests
import com.bookk.appointments.domain.api.operation.DeleteSentReminders
import com.bookk.appointments.domain.api.operation.DeleteUserAppointmentData
import com.bookk.appointments.domain.api.operation.EditSettings
import com.bookk.appointments.domain.api.operation.EnableAppointmentsForBusiness
import com.bookk.appointments.domain.api.operation.GetAnalyticsDays
import com.bookk.appointments.domain.api.operation.GetAnalyticsVisits
import com.bookk.appointments.domain.api.operation.GetAppointment
import com.bookk.appointments.domain.api.operation.GetAppointmentHistory
import com.bookk.appointments.domain.api.operation.GetAppointmentRequest
import com.bookk.appointments.domain.api.operation.GetAppointmentRequestHistory
import com.bookk.appointments.domain.api.operation.GetAppointmentRequests
import com.bookk.appointments.domain.api.operation.GetAppointmentsForDate
import com.bookk.appointments.domain.api.operation.GetAvailableSlots
import com.bookk.appointments.domain.api.operation.GetBookingByReference
import com.bookk.appointments.domain.api.operation.GetBookingConflicts
import com.bookk.appointments.domain.api.operation.GetBookingInfo
import com.bookk.appointments.domain.api.operation.GetClientAppointmentStats
import com.bookk.appointments.domain.api.operation.GetOwnAppointmentHistory
import com.bookk.appointments.domain.api.operation.GetOwnAppointmentRequestHistory
import com.bookk.appointments.domain.api.operation.GetSavedBusinesses
import com.bookk.appointments.domain.api.operation.GetSettings
import com.bookk.appointments.domain.api.operation.GetUpcomingBookings
import com.bookk.appointments.domain.api.operation.IsAppointmentsEnabled
import com.bookk.appointments.domain.api.operation.MarkAppointmentNoShow
import com.bookk.appointments.domain.api.operation.MarkAppointmentsCompleted
import com.bookk.appointments.domain.api.operation.ReassignEmployeeBookings
import com.bookk.appointments.domain.api.operation.RemoveSavedBusiness
import com.bookk.appointments.domain.api.operation.ReportOnboardingStages
import com.bookk.appointments.domain.api.operation.SaveBusiness
import com.bookk.appointments.domain.api.operation.SeedDemoAppointments
import com.bookk.appointments.domain.api.operation.SendReminders
import com.bookk.appointments.domain.api.operation.UpdateAppointment
import com.bookk.appointments.domain.api.operation.UpdateAppointmentRequest
import com.bookk.appointments.domain.api.operation.WithdrawAppointmentRequest
import com.bookk.appointments.domain.impl.event.AppointmentEventHandler
import com.bookk.appointments.domain.impl.operation.CancelAppointmentImpl
import com.bookk.appointments.domain.impl.operation.CompleteAppointmentImpl
import com.bookk.appointments.domain.impl.operation.CreateAppointmentImpl
import com.bookk.appointments.domain.impl.operation.CreateAppointmentRequestImpl
import com.bookk.appointments.domain.impl.operation.CreateInstantAppointmentImpl
import com.bookk.appointments.domain.impl.operation.DeclineAppointmentRequestImpl
import com.bookk.appointments.domain.impl.operation.DeleteBusinessAppointmentDataImpl
import com.bookk.appointments.domain.impl.operation.DeleteClientAppointmentDataImpl
import com.bookk.appointments.domain.impl.operation.DeleteExpiredRequestsImpl
import com.bookk.appointments.domain.impl.operation.DeleteExpiredTombstonesImpl
import com.bookk.appointments.domain.impl.operation.DeleteOutdatedRequestsImpl
import com.bookk.appointments.domain.impl.operation.DeleteSentRemindersImpl
import com.bookk.appointments.domain.impl.operation.DeleteUserAppointmentDataImpl
import com.bookk.appointments.domain.impl.operation.EditSettingsImpl
import com.bookk.appointments.domain.impl.operation.EnableAppointmentsForBusinessImpl
import com.bookk.appointments.domain.impl.operation.EndAppointmentsDemo
import com.bookk.appointments.domain.impl.operation.ExportBusinessAppointmentsImpl
import com.bookk.appointments.domain.impl.operation.ExportUserAppointmentsImpl
import com.bookk.appointments.domain.impl.operation.GetAnalyticsDaysImpl
import com.bookk.appointments.domain.impl.operation.GetAnalyticsVisitsImpl
import com.bookk.appointments.domain.impl.operation.GetAppointmentHistoryImpl
import com.bookk.appointments.domain.impl.operation.GetAppointmentImpl
import com.bookk.appointments.domain.impl.operation.GetAppointmentRequestHistoryImpl
import com.bookk.appointments.domain.impl.operation.GetAppointmentRequestImpl
import com.bookk.appointments.domain.impl.operation.GetAppointmentRequestsImpl
import com.bookk.appointments.domain.impl.operation.GetAppointmentsForDateImpl
import com.bookk.appointments.domain.impl.operation.GetAvailableSlotsImpl
import com.bookk.appointments.domain.impl.operation.GetBookingByReferenceImpl
import com.bookk.appointments.domain.impl.operation.GetBookingConflictsImpl
import com.bookk.appointments.domain.impl.operation.GetBookingInfoImpl
import com.bookk.appointments.domain.impl.operation.GetClientAppointmentStatsImpl
import com.bookk.appointments.domain.impl.operation.GetEmployeeUpcomingBookingsImpl
import com.bookk.appointments.domain.impl.operation.GetOwnAppointmentHistoryImpl
import com.bookk.appointments.domain.impl.operation.GetOwnAppointmentRequestHistoryImpl
import com.bookk.appointments.domain.impl.operation.GetSavedBusinessesImpl
import com.bookk.appointments.domain.impl.operation.GetSettingsImpl
import com.bookk.appointments.domain.impl.operation.GetUpcomingBookingsImpl
import com.bookk.appointments.domain.impl.operation.IsAppointmentsEnabledImpl
import com.bookk.appointments.domain.impl.operation.LinkClientUser
import com.bookk.appointments.domain.impl.operation.MarkAppointmentNoShowImpl
import com.bookk.appointments.domain.impl.operation.MarkAppointmentsCompletedImpl
import com.bookk.appointments.domain.impl.operation.ReassignEmployeeBookingsImpl
import com.bookk.appointments.domain.impl.operation.RemoveSavedBusinessImpl
import com.bookk.appointments.domain.impl.operation.ReportOnboardingStagesImpl
import com.bookk.appointments.domain.impl.operation.SaveBusinessImpl
import com.bookk.appointments.domain.impl.operation.SeedDemoAppointmentsImpl
import com.bookk.appointments.domain.impl.operation.SendRemindersImpl
import com.bookk.appointments.domain.impl.operation.SyncEmployeePermission
import com.bookk.appointments.domain.impl.operation.UpdateAppointmentImpl
import com.bookk.appointments.domain.impl.operation.UpdateAppointmentRequestImpl
import com.bookk.appointments.domain.impl.operation.UpdateBusinessInformation
import com.bookk.appointments.domain.impl.operation.UpdateClientContact
import com.bookk.appointments.domain.impl.operation.WithdrawAppointmentRequestImpl
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.server.appointments.client.api.employee.GetEmployeeUpcomingBookings
import com.bookk.server.appointments.client.api.export.ExportBusinessAppointments
import com.bookk.server.appointments.client.api.export.ExportUserAppointments
import com.bookk.server.business.client.api.onboarding.OnboardingStageGauges
import org.koin.core.module.dsl.scopedOf
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.time.Clock

val AppointmentsScope: Qualifier = named(APPOINTMENTS_SCHEMA)

fun appointmentsDomainModule() = module {
    scope(AppointmentsScope) {
        scopedOf(::CreateAppointmentImpl) bind CreateAppointment::class
        scopedOf(::EnableAppointmentsForBusinessImpl) bind EnableAppointmentsForBusiness::class
        scopedOf(::SeedDemoAppointmentsImpl) bind SeedDemoAppointments::class
        scopedOf(::AppointmentEventHandler) bind EventHandler::class
        scopedOf(::DeleteBusinessAppointmentDataImpl) bind DeleteBusinessAppointmentData::class
        scopedOf(::EditSettingsImpl) bind EditSettings::class
        scopedOf(::GetSettingsImpl) bind GetSettings::class
        scoped<CreateAppointmentRequest> {
            CreateAppointmentRequestImpl(
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                get(),
                Clock.System,
            )
        }
        scopedOf(::CreateInstantAppointmentImpl) bind CreateInstantAppointment::class
        scopedOf(::GetAppointmentRequestsImpl) bind GetAppointmentRequests::class
        scopedOf(::GetAppointmentRequestHistoryImpl) bind GetAppointmentRequestHistory::class
        scopedOf(::GetAppointmentImpl) bind GetAppointment::class
        scopedOf(::GetAppointmentRequestImpl) bind GetAppointmentRequest::class
        scopedOf(::GetBookingByReferenceImpl) bind GetBookingByReference::class
        scopedOf(::GetAppointmentsForDateImpl) bind GetAppointmentsForDate::class
        scopedOf(::GetAppointmentHistoryImpl) bind GetAppointmentHistory::class
        scopedOf(::GetClientAppointmentStatsImpl) bind GetClientAppointmentStats::class
        scopedOf(::UpdateAppointmentImpl) bind UpdateAppointment::class
        scopedOf(::UpdateAppointmentRequestImpl) bind UpdateAppointmentRequest::class
        scopedOf(::ReassignEmployeeBookingsImpl) bind ReassignEmployeeBookings::class
        scopedOf(::CancelAppointmentImpl) bind CancelAppointment::class
        scopedOf(::MarkAppointmentNoShowImpl) bind MarkAppointmentNoShow::class
        scopedOf(::CompleteAppointmentImpl) bind CompleteAppointment::class
        scopedOf(::UpdateBusinessInformation)
        scopedOf(::EndAppointmentsDemo)
        scopedOf(::SyncEmployeePermission)
        scopedOf(::LinkClientUser)
        scopedOf(::UpdateClientContact)
        scopedOf(::DeclineAppointmentRequestImpl) bind DeclineAppointmentRequest::class
        scopedOf(::WithdrawAppointmentRequestImpl) bind WithdrawAppointmentRequest::class
        scopedOf(::IsAppointmentsEnabledImpl) bind IsAppointmentsEnabled::class
        scopedOf(::GetUpcomingBookingsImpl) bind GetUpcomingBookings::class
        scoped<GetAvailableSlots> { GetAvailableSlotsImpl(get(), get(), get(), get(), get(), Clock.System) }
        scoped<GetBookingConflicts> { GetBookingConflictsImpl(get(), get(), get(), get(), get(), Clock.System) }
        scoped<GetAnalyticsDays> { GetAnalyticsDaysImpl(get(), get(), get(), get(), Clock.System) }
        scoped<GetAnalyticsVisits> { GetAnalyticsVisitsImpl(get(), get(), get(), get(), Clock.System) }
        scoped<GetOwnAppointmentHistory> { GetOwnAppointmentHistoryImpl(get(), get(), Clock.System) }
        scoped<SendReminders> { SendRemindersImpl(get(), get(), get(), Clock.System) }
        scoped<DeleteSentReminders> { DeleteSentRemindersImpl(get(), get(), Clock.System) }
        scoped<GetOwnAppointmentRequestHistory> { GetOwnAppointmentRequestHistoryImpl(get(), get(), Clock.System) }
        scopedOf(::GetSavedBusinessesImpl) bind GetSavedBusinesses::class
        scopedOf(::GetBookingInfoImpl) bind GetBookingInfo::class
        scopedOf(::SaveBusinessImpl) bind SaveBusiness::class
        scopedOf(::RemoveSavedBusinessImpl) bind RemoveSavedBusiness::class
        scopedOf(::MarkAppointmentsCompletedImpl) bind MarkAppointmentsCompleted::class
        scoped { OnboardingStageGauges(get()) }
        scopedOf(::ReportOnboardingStagesImpl) bind ReportOnboardingStages::class
        scopedOf(::DeleteOutdatedRequestsImpl) bind DeleteOutdatedRequests::class
        scopedOf(::DeleteExpiredRequestsImpl) bind DeleteExpiredRequests::class
        scopedOf(::DeleteExpiredTombstonesImpl) bind DeleteExpiredTombstones::class
        scopedOf(::DeleteUserAppointmentDataImpl) bind DeleteUserAppointmentData::class
        scopedOf(::ExportUserAppointmentsImpl) bind ExportUserAppointments::class
        scopedOf(::ExportBusinessAppointmentsImpl) bind ExportBusinessAppointments::class
        scopedOf(::GetEmployeeUpcomingBookingsImpl) bind GetEmployeeUpcomingBookings::class
        scopedOf(::DeleteClientAppointmentDataImpl) bind DeleteClientAppointmentData::class
    }
}
