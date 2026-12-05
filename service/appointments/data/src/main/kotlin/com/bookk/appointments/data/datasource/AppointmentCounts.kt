package com.bookk.appointments.data.datasource

import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange

internal data class AppointmentCounts(val appointments: Int, val noShows: Int) {

    operator fun plus(other: AppointmentCounts): AppointmentCounts {
        return AppointmentCounts(appointments + other.appointments, noShows + other.noShows)
    }

    operator fun minus(other: AppointmentCounts): AppointmentCounts {
        return AppointmentCounts(appointments - other.appointments, noShows - other.noShows)
    }

    companion object {
        val ZERO = AppointmentCounts(appointments = 0, noShows = 0)

        fun ofAppointmentIn(status: AppointmentStatus?): AppointmentCounts {
            return when (status) {
                null, AppointmentStatus.CANCELLED -> ZERO

                AppointmentStatus.NO_SHOW -> AppointmentCounts(appointments = 1, noShows = 1)

                AppointmentStatus.SCHEDULED, AppointmentStatus.COMPLETED, AppointmentStatus.UNRESOLVED -> {
                    AppointmentCounts(appointments = 1, noShows = 0)
                }
            }
        }
    }
}

internal fun AppointmentStatusChange.countsDelta(): AppointmentCounts {
    return AppointmentCounts.ofAppointmentIn(to) - AppointmentCounts.ofAppointmentIn(from)
}

internal fun Iterable<AppointmentCounts>.total(): AppointmentCounts {
    return fold(AppointmentCounts.ZERO, AppointmentCounts::plus)
}
