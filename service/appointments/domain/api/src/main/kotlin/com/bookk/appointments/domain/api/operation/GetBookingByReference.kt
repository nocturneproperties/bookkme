package com.bookk.appointments.domain.api.operation

import com.bookk.appointments.domain.api.entity.BookingByReference
import kotlin.uuid.Uuid

interface GetBookingByReference {
    suspend operator fun invoke(userId: Uuid, businessId: Uuid, reference: Int): Result<BookingByReference>
}
