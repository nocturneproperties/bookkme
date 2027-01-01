package com.bookk.billing.domain.api.operation

interface AnnounceEndedEntitlements {
    suspend operator fun invoke(): Result<Unit>
}
