package com.bookk.appointments.domain.api.operation

interface SendReminders {
    suspend operator fun invoke(): Result<Unit>
}
