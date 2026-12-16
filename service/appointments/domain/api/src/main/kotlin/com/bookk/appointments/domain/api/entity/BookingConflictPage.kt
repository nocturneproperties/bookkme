package com.bookk.appointments.domain.api.entity

import com.bookk.core.domain.entity.Page
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
class BookingConflictPage(
    @ProtoNumber(1) val data: List<BookingConflict>,
    @ProtoNumber(2) val nextCursor: String?,
) {
    companion object {
        fun of(page: Page<BookingConflict>): BookingConflictPage {
            return BookingConflictPage(data = page.items, nextCursor = page.nextCursor)
        }
    }
}
