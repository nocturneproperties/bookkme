package com.bookk.billing.domain.api.operation

interface DeleteExpiredTombstones {
    suspend operator fun invoke(): Result<Unit>
}
