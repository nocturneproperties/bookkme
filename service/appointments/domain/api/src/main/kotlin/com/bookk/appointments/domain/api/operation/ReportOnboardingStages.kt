package com.bookk.appointments.domain.api.operation

interface ReportOnboardingStages {
    suspend operator fun invoke(): Result<Unit>
}
