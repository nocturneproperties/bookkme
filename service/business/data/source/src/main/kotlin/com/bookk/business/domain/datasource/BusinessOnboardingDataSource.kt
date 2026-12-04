package com.bookk.business.domain.datasource

import com.bookk.business.domain.api.business.entity.BusinessOnboardingCounts

interface BusinessOnboardingDataSource {
    suspend fun countStages(): BusinessOnboardingCounts
}
