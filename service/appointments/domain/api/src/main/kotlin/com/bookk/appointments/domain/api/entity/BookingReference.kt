package com.bookk.appointments.domain.api.entity

import java.util.concurrent.atomic.AtomicInteger

object BookingReference {
    const val MIN = 1_000_000
    const val MAX = 9_999_999

    private val stubReferences = AtomicInteger(MIN)

    fun isValid(reference: Int): Boolean {
        return reference in MIN..MAX
    }

    fun stub(): Int {
        return stubReferences.getAndIncrement()
    }
}
