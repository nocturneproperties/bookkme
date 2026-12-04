package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.domain.api.entity.AppointmentsOnboardingCounts
import com.bookk.appointments.domain.datasource.AppointmentsOnboardingDataSource
import com.bookk.core.data.DataSource
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.exists
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll

internal class AppointmentsOnboardingDataSourceImpl : DataSource(), AppointmentsOnboardingDataSource {

    override suspend fun countStages(): AppointmentsOnboardingCounts = dbQuery {
        val hasRequest = exists(
            AppointmentRequestTable.select(AppointmentRequestTable.id)
                .where { AppointmentRequestTable.businessId eq AppointmentBusinessTable.id },
        )
        val hasClientBooking = exists(
            AppointmentTable.select(AppointmentTable.id).where {
                val ofBusiness = AppointmentTable.businessId eq AppointmentBusinessTable.id
                ofBusiness and (AppointmentTable.clientUserId eq AppointmentTable.initiatorUserId)
            },
        )
        val hasAppointment = exists(
            AppointmentTable.select(AppointmentTable.id)
                .where { AppointmentTable.businessId eq AppointmentBusinessTable.id },
        )
        AppointmentsOnboardingCounts(
            appointmentsEnabled = countRealBusinesses(AppointmentBusinessTable.enabled eq true),
            bookingRequested = countRealBusinesses(hasRequest or hasClientBooking),
            withAppointment = countRealBusinesses(hasAppointment),
        )
    }

    private fun countRealBusinesses(stageReached: Op<Boolean>): Long {
        return AppointmentBusinessTable.selectAll()
            .where { (AppointmentBusinessTable.demo eq false) and stageReached }
            .count()
    }
}
