package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.domain.datasource.BookingReferenceDataSource
import com.bookk.core.data.DataSource
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.select
import kotlin.uuid.Uuid

internal class BookingReferenceDataSourceImpl : DataSource(), BookingReferenceDataSource {

    override suspend fun getTaken(businessId: Uuid, candidates: Collection<Int>): Set<Int> {
        if (candidates.isEmpty()) return emptySet()
        return dbQuery {
            takenByAppointments(businessId, candidates) + takenByRequests(businessId, candidates)
        }
    }

    private fun takenByAppointments(businessId: Uuid, candidates: Collection<Int>): Set<Int> {
        val ofBusiness = AppointmentTable.businessId eq businessId
        return AppointmentTable
            .select(AppointmentTable.reference)
            .where { ofBusiness and (AppointmentTable.reference inList candidates) }
            .map { it[AppointmentTable.reference] }
            .toSet()
    }

    private fun takenByRequests(businessId: Uuid, candidates: Collection<Int>): Set<Int> {
        val ofBusiness = AppointmentRequestTable.businessId eq businessId
        return AppointmentRequestTable
            .select(AppointmentRequestTable.reference)
            .where { ofBusiness and (AppointmentRequestTable.reference inList candidates) }
            .map { it[AppointmentRequestTable.reference] }
            .toSet()
    }
}
