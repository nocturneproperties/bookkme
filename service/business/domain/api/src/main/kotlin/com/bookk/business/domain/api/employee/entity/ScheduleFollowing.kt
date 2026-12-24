package com.bookk.business.domain.api.employee.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import library.schedule.Schedule

@Serializable
enum class ScheduleFollowing {
    @ProtoNumber(0)
    OWN,

    @ProtoNumber(1)
    WORKING_WEEK,

    @ProtoNumber(2)
    FULL,
    ;

    fun scheduleFor(own: Schedule, business: Schedule): Schedule {
        return when (this) {
            OWN -> own
            WORKING_WEEK -> business.workingWeek().copy(dayOffs = own.dayOffs, extraWorkDays = own.extraWorkDays)
            FULL -> business
        }
    }
}
