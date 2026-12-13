package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

@Serializable
enum class ReminderOffset(val before: Duration) {
    @ProtoNumber(1)
    ONE_HOUR(1.hours),

    @ProtoNumber(2)
    TWO_HOURS(2.hours),

    @ProtoNumber(3)
    ONE_DAY(24.hours),

    @ProtoNumber(4)
    TWO_DAYS(48.hours),
}
