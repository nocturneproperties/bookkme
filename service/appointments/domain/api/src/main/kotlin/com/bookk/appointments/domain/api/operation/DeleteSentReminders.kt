package com.bookk.appointments.domain.api.operation

interface DeleteSentReminders {
    suspend operator fun invoke(): Result<Unit>
}
