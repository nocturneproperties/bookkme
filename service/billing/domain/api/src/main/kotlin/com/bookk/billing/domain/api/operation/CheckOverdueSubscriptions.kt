package com.bookk.billing.domain.api.operation

interface CheckOverdueSubscriptions {
    suspend operator fun invoke(): Result<Unit>
}
