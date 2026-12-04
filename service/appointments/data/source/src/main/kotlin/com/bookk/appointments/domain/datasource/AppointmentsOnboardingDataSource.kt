package com.bookk.appointments.domain.datasource

import com.bookk.appointments.domain.api.entity.AppointmentsOnboardingCounts

interface AppointmentsOnboardingDataSource {
    suspend fun countStages(): AppointmentsOnboardingCounts
}
