package com.bookk.appointments.domain.datasource

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentHistoryFilter
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.BookedRange
import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.appointments.domain.api.entity.EmployeeSnapshot
import com.bookk.appointments.domain.api.entity.OwnAppointmentFilter
import com.bookk.appointments.domain.api.entity.PriceAdjustment
import com.bookk.appointments.domain.api.entity.StartBounds
import com.bookk.core.domain.entity.Page
import com.bookk.core.domain.entity.PageRequest
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface AppointmentDataSource {
    suspend fun create(request: AppointmentRequest): Appointment
    suspend fun create(appointment: Appointment): Appointment
    suspend fun get(id: Uuid): Appointment
    suspend fun getForUpdate(id: Uuid): Appointment
    suspend fun getByReference(businessId: Uuid, reference: Int): Appointment?
    suspend fun getAll(businessId: Uuid): List<Appointment>
    suspend fun getAllByIds(ids: Collection<Uuid>): List<Appointment>
    suspend fun getUpcomingOfClientUser(clientUserId: Uuid, endingAfter: Instant, limit: Int): List<Appointment>
    suspend fun getPageOfClientUser(
        clientUserId: Uuid,
        filter: OwnAppointmentFilter,
        now: Instant,
        page: PageRequest,
    ): Page<Appointment>
    suspend fun getAllForDate(businessId: Uuid, range: ClosedRange<Instant>, employeeId: Uuid?): List<Appointment>
    suspend fun getHistoryPage(
        businessId: Uuid,
        filter: AppointmentHistoryFilter,
        starts: StartBounds,
        page: PageRequest,
    ): Page<Appointment>
    suspend fun update(appointment: Appointment): Appointment
    suspend fun delete(id: Uuid)
    suspend fun getEmployeeBookings(
        businessId: Uuid,
        employeeId: Uuid,
        overlapping: OpenEndRange<Instant>,
    ): List<BookedRange>
    suspend fun getBlocking(
        businessId: Uuid,
        requests: Collection<AppointmentRequest>,
        gap: Duration,
    ): List<Appointment>
    suspend fun cancel(id: Uuid, reason: String): Appointment
    suspend fun cancelAll(ids: Collection<Uuid>, reason: String): List<AppointmentStatusChange>
    suspend fun markCompleted(now: Instant)
    suspend fun markUnresolved(before: Instant)
    suspend fun markCompletedByUser(id: Uuid): Appointment
    suspend fun reopen(id: Uuid)
    suspend fun adjustPrice(id: Uuid, adjustment: PriceAdjustment): Appointment
    suspend fun markNoShow(id: Uuid): Appointment
    suspend fun getClientIdsOfUserForUpdate(clientUserId: Uuid): Set<Uuid>
    suspend fun anonymizeClientUser(clientUserId: Uuid)
    suspend fun unlinkInitiator(initiatorUserId: Uuid)
    suspend fun getUpcomingIdsOfUserForUpdate(userId: Uuid, startingAfter: Instant): List<Uuid>
    suspend fun markEmployeeRemoved(ids: Collection<Uuid>)
    suspend fun getUpcomingIdsOfEmployeeForUpdate(
        businessId: Uuid,
        employeeId: Uuid,
        startingAfter: Instant,
    ): List<Uuid>
    suspend fun countUpcomingOfEmployee(businessId: Uuid, employeeId: Uuid, startingAfter: Instant): Long
    suspend fun moveToEmployee(businessId: Uuid, ids: Collection<Uuid>, employee: EmployeeSnapshot)
    suspend fun getUpcomingIdsOfClientForUpdate(businessId: Uuid, clientId: Uuid, startingAfter: Instant): List<Uuid>
    suspend fun anonymizeClient(businessId: Uuid, clientId: Uuid)
    suspend fun reassignClients(businessId: Uuid, fromClientIds: Collection<Uuid>, toClientId: Uuid): Boolean
    suspend fun linkClientUser(businessId: Uuid, clientId: Uuid, userId: Uuid)
    suspend fun updateClientContact(businessId: Uuid, clientId: Uuid, contact: ClientContact)
}
