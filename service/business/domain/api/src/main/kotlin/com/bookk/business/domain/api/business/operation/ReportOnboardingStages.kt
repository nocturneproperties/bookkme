package com.bookk.business.domain.api.business.operation

interface ReportOnboardingStages {
    suspend operator fun invoke(): Result<Unit>
}
