package com.bookk.notifications.domain.api

interface DeleteExpiredTombstones {
    suspend operator fun invoke(): Result<Unit>
}
