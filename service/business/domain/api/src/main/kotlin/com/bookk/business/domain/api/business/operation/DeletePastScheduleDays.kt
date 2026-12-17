package com.bookk.business.domain.api.business.operation

interface DeletePastScheduleDays {
    suspend operator fun invoke(): Result<Unit>
}
