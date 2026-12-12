package com.bookk.appointments.domain.api.entity

import kotlin.time.Instant

data class ClientContact(
    val fullName: String,
    val phone: String?,
    val email: String?,
    val updatedAt: Instant,
) {
    companion object {
        fun stub(
            fullName: String = "Olena Kovalenko",
            phone: String? = "+380501234567",
            email: String? = "olena@example.com",
            updatedAt: Instant = Instant.fromEpochMilliseconds(1_000),
        ) = ClientContact(fullName = fullName, phone = phone, email = email, updatedAt = updatedAt)
    }
}
