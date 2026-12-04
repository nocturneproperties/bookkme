package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentsOnboardingCounts
import com.bookk.appointments.domain.api.operation.ReportOnboardingStages
import com.bookk.appointments.domain.datasource.AppointmentsOnboardingDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.business.client.api.onboarding.OnboardingStage
import com.bookk.server.business.client.api.onboarding.OnboardingStageGauges

internal class ReportOnboardingStagesImpl(
    private val onboardingDataSource: AppointmentsOnboardingDataSource,
    private val transactionManager: TransactionManager,
    private val gauges: OnboardingStageGauges,
) : ReportOnboardingStages {
    override suspend fun invoke(): Result<Unit> {
        return transactionManager.transaction { onboardingDataSource.countStages() }
            .map { counts -> gauges.record(counts.byStage()) }
    }

    private fun AppointmentsOnboardingCounts.byStage(): Map<OnboardingStage, Long> {
        return mapOf(
            OnboardingStage.APPOINTMENTS_ENABLED to appointmentsEnabled,
            OnboardingStage.BOOKING_REQUESTED to bookingRequested,
            OnboardingStage.HAS_APPOINTMENT to withAppointment,
        )
    }
}
