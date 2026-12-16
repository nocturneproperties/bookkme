package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.BookingConflictPage
import kotlin.uuid.Uuid

interface GetBookingConflicts {
    suspend operator fun invoke(
        userId: Uuid,
        businessId: Uuid,
        employeeId: Uuid?,
        limit: Int?,
        cursor: String?,
    ): Result<BookingConflictPage>
}
