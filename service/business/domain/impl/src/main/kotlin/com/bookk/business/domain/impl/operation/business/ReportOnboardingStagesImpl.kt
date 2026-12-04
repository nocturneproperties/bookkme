package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.BusinessOnboardingCounts
import com.bookk.business.domain.api.business.operation.ReportOnboardingStages
import com.bookk.business.domain.datasource.BusinessOnboardingDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.business.client.api.onboarding.OnboardingStage
import com.bookk.server.business.client.api.onboarding.OnboardingStageGauges

internal class ReportOnboardingStagesImpl(
    private val onboardingDataSource: BusinessOnboardingDataSource,
    private val transactionManager: TransactionManager,
    private val gauges: OnboardingStageGauges,
) : ReportOnboardingStages {
    override suspend fun invoke(): Result<Unit> {
        return transactionManager.transaction { onboardingDataSource.countStages() }
            .map { counts -> gauges.record(counts.byStage()) }
    }

    private fun BusinessOnboardingCounts.byStage(): Map<OnboardingStage, Long> {
        return mapOf(
            OnboardingStage.CREATED to created,
            OnboardingStage.HAS_SERVICE to withService,
            OnboardingStage.WORK_HOURS_SET to withWorkHours,
            OnboardingStage.HAS_LINK to withLink,
        )
    }
}
