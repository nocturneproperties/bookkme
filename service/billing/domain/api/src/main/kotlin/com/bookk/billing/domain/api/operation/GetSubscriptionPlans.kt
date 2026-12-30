package com.bookk.billing.domain.api.operation

import com.bookk.billing.domain.api.entity.SubscriptionPlans

interface GetSubscriptionPlans {
    suspend operator fun invoke(): Result<SubscriptionPlans>
}
