package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AssignedRequestRef
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.PendingRequestRef
import com.bookk.appointments.domain.api.operation.DeleteUserAppointmentData
import com.bookk.appointments.domain.datasource.AppointmentDataSource
import com.bookk.appointments.domain.datasource.AppointmentPermissionDataSource
import com.bookk.appointments.domain.datasource.AppointmentRequestDataSource
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.appointments.domain.datasource.DeletedUserDataSource
import com.bookk.appointments.domain.datasource.SavedBusinessDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.library.serializer.moneyFormatter
import com.bookk.server.appointments.client.api.event.AppointmentEvent
import com.bookk.server.appointments.client.api.event.CancellationReasonKind
import library.encryption.SubjectKeys
import org.slf4j.LoggerFactory
import kotlin.time.Clock
import kotlin.uuid.Uuid

private val deleteUserAppointmentDataLogger = LoggerFactory.getLogger(DeleteUserAppointmentDataImpl::class.java)

internal class DeleteUserAppointmentDataImpl(
    private val deletedUserDataSource: DeletedUserDataSource,
    private val appointmentDataSource: AppointmentDataSource,
    private val requestDataSource: AppointmentRequestDataSource,
    private val appointmentPermissionDataSource: AppointmentPermissionDataSource,
    private val subscriptionDataSource: AppointmentSubscriptionDataSource,
    private val savedBusinessDataSource: SavedBusinessDataSource,
    private val statsDataSource: ClientAppointmentStatsDataSource,
    private val eventProducer: StandardEventProducer,
    private val subjectKeys: SubjectKeys,
    private val transactionManager: TransactionManager,
) : DeleteUserAppointmentData {

    override suspend fun invoke(userId: Uuid): Result<Unit> = transactionManager.transaction {
        deletedUserDataSource.markDeleted(userId)
        val erasure = select(userId)

        deleteClientData(userId, erasure.client)
        deleteBusinessData(userId, erasure.business)

        notifyClientErasure(erasure.client, erasure.businesses)
        notifyBusinessErasure(userId, erasure.business, erasure.businesses)

        subjectKeys.shredAll(erasure.subjectIds(userId))
    }

    private suspend fun select(userId: Uuid): UserErasure {
        val upcomingIds = appointmentDataSource.getUpcomingIdsOfUserForUpdate(userId, Clock.System.now())
        val clientRows = lockClientRows(userId)
        val businessRows = lockBusinessRows(userId)
        val (booked, served) = appointmentDataSource.getAllByIds(upcomingIds).partition { it.client.userId == userId }
        val client = clientErasure(userId, clientRows, booked)
        val business = businessErasure(businessRows, served)
        val businesses = businessSnapshots(client.notifiedBusinessIds + business.notifiedBusinessIds)
        return UserErasure(client, business, businesses)
    }

    private suspend fun lockClientRows(userId: Uuid): LockedClientRows {
        return LockedClientRows(
            appointmentClientIds = appointmentDataSource.getClientIdsOfUserForUpdate(userId),
            requestClientIds = requestDataSource.getClientIdsOfUserForUpdate(userId),
            pendingRequests = requestDataSource.getPendingOfClientUserForUpdate(userId),
        )
    }

    private suspend fun lockBusinessRows(userId: Uuid): LockedBusinessRows {
        val assignedRequests = requestDataSource.getPendingAssignedToUserForUpdate(userId)
        val ownedBusinessIds = subscriptionDataSource.getBusinessIdsOwnedByForUpdate(userId)
        val ownedBusinessClientIds = subscriptionDataSource.getClientIdsForUpdate(ownedBusinessIds)
        return LockedBusinessRows(assignedRequests, ownedBusinessIds, ownedBusinessClientIds)
    }

    private fun clientErasure(userId: Uuid, rows: LockedClientRows, booked: List<Appointment>): ClientErasure {
        val bookedWithOthers = booked.filterNot { it.employee.userId == userId }
        return ClientErasure(rows, booked, bookedWithOthers)
    }

    private suspend fun businessErasure(rows: LockedBusinessRows, served: List<Appointment>): BusinessErasure {
        val owned = rows.ownedBusinessIds.toSet()
        val (cancelled, unassigned) = served.partition { it.businessId in owned }
        val unassignedRequests = rows.assignedRequests.filterNot { it.businessId in owned }
        val unassignedBusinessIds = (unassigned.map { it.businessId } + unassignedRequests.map { it.businessId })
            .distinct()
        val allowedToUpdate = appointmentPermissionDataSource.getUserIdsAllowedToUpdate(unassignedBusinessIds)
        return BusinessErasure(rows, cancelled, unassigned, unassignedRequests, allowedToUpdate)
    }

    private suspend fun businessSnapshots(businessIds: List<Uuid>): Map<Uuid, BusinessSnapshot> {
        return businessIds.distinct().mapNotNull { businessId ->
            subscriptionDataSource.getBusinessSnapshot(businessId) ?: run {
                deleteUserAppointmentDataLogger.error(
                    "No business with id $businessId exists, nobody is notified of the user's appointments",
                )
                null
            }
        }.associateBy { it.id }
    }

    private suspend fun deleteClientData(userId: Uuid, client: ClientErasure) {
        val cancellations =
            appointmentDataSource.cancelAll(client.booked.map { it.id }, ACCOUNT_DELETED_CANCELLATION_REASON)
        appointmentDataSource.anonymizeClientUser(userId)
        statsDataSource.recordAll(cancellations)
        statsDataSource.deleteForClients(client.rows.appointmentClientIds)
        appointmentDataSource.unlinkInitiator(userId)
        requestDataSource.deleteForClientUser(userId)
        savedBusinessDataSource.deleteForUser(userId)
    }

    private suspend fun deleteBusinessData(userId: Uuid, business: BusinessErasure) {
        val cancellations =
            appointmentDataSource.cancelAll(business.cancelled.map { it.id }, EMPLOYEE_DELETED_CANCELLATION_REASON)
        statsDataSource.recordAll(cancellations)
        appointmentDataSource.markEmployeeRemoved(business.unassigned.map { it.id })
        requestDataSource.markEmployeeRemoved(business.unassignedRequests.map { it.id })
        requestDataSource.deleteAnsweredAssignedTo(userId)
        appointmentPermissionDataSource.deleteForUser(userId)
        subscriptionDataSource.detachBusinesses(business.rows.ownedBusinessIds)
    }

    private suspend fun notifyClientErasure(client: ClientErasure, businesses: Map<Uuid, BusinessSnapshot>) {
        client.bookedWithOthers.forEach { appointment ->
            val business = businesses[appointment.businessId] ?: return@forEach
            eventProducer.send(employeeNotification(appointment, business))
        }
        client.rows.pendingRequests.forEach { request ->
            eventProducer.send(AppointmentEvent.RequestResolved(request.id, request.employeeUserId))
        }
    }

    private fun employeeNotification(
        appointment: Appointment,
        business: BusinessSnapshot,
    ): AppointmentEvent.CancelledForDeletedClient {
        return AppointmentEvent.CancelledForDeletedClient(
            employeeUserId = appointment.employee.userId,
            from = appointment.date,
            to = appointment.dateEnd,
            timeZone = business.timeZone,
            businessName = business.name,
            appointmentId = appointment.id,
            businessId = appointment.businessId,
        )
    }

    private suspend fun notifyBusinessErasure(
        userId: Uuid,
        business: BusinessErasure,
        businesses: Map<Uuid, BusinessSnapshot>,
    ) {
        notifyCancelledClients(business.cancelled, businesses)
        notifyLeftWithoutEmployee(userId, business, businesses)
    }

    private suspend fun notifyCancelledClients(cancelled: List<Appointment>, businesses: Map<Uuid, BusinessSnapshot>) {
        cancelled.forEach { appointment ->
            val business = businesses[appointment.businessId] ?: return@forEach
            val clientUserId = appointment.client.userId ?: return@forEach
            eventProducer.send(clientNotification(clientUserId, appointment, business))
        }
    }

    private fun clientNotification(
        clientUserId: Uuid,
        appointment: Appointment,
        business: BusinessSnapshot,
    ): AppointmentEvent.Cancelled {
        return AppointmentEvent.Cancelled(
            clientUserId = clientUserId,
            employeeUserId = appointment.employee.userId,
            from = appointment.date,
            to = appointment.dateEnd,
            timeZone = business.timeZone,
            businessName = business.name,
            price = moneyFormatter.print(appointment.totalAmount),
            reason = EMPLOYEE_DELETED_CANCELLATION_REASON,
            appointmentId = appointment.id,
            businessId = appointment.businessId,
            reasonKind = CancellationReasonKind.EMPLOYEE_DELETED,
        )
    }

    private suspend fun notifyLeftWithoutEmployee(
        userId: Uuid,
        business: BusinessErasure,
        businesses: Map<Uuid, BusinessSnapshot>,
    ) {
        business.unassignedByEmployee().forEach { (employment, counts) ->
            val snapshot = businesses[employment.businessId] ?: return@forEach
            recipientsOf(snapshot, business.allowedToUpdate, userId).forEach { recipientUserId ->
                eventProducer.send(leftWithoutEmployee(recipientUserId, snapshot, employment, counts))
            }
        }
    }

    private fun recipientsOf(
        business: BusinessSnapshot,
        allowedToUpdate: Map<Uuid, Set<Uuid>>,
        erasedUserId: Uuid,
    ): Set<Uuid> {
        return setOf(business.ownerUserId) + allowedToUpdate[business.id].orEmpty() - erasedUserId
    }

    private fun leftWithoutEmployee(
        recipientUserId: Uuid,
        business: BusinessSnapshot,
        employment: Employment,
        counts: UnassignedCounts,
    ): AppointmentEvent.LeftWithoutEmployee {
        return AppointmentEvent.LeftWithoutEmployee(
            recipientUserId = recipientUserId,
            businessId = business.id,
            businessName = business.name,
            employeeId = employment.employeeId,
            appointmentCount = counts.appointments,
            requestCount = counts.requests,
        )
    }

    private class UserErasure(
        val client: ClientErasure,
        val business: BusinessErasure,
        val businesses: Map<Uuid, BusinessSnapshot>,
    ) {
        fun subjectIds(userId: Uuid): Set<Uuid> {
            val clientIds = client.rows.appointmentClientIds + client.rows.requestClientIds
            return setOf(userId) + clientIds + business.rows.ownedBusinessClientIds
        }
    }

    private class LockedClientRows(
        val appointmentClientIds: Set<Uuid>,
        val requestClientIds: Set<Uuid>,
        val pendingRequests: List<PendingRequestRef>,
    )

    private class ClientErasure(
        val rows: LockedClientRows,
        val booked: List<Appointment>,
        val bookedWithOthers: List<Appointment>,
    ) {
        val notifiedBusinessIds: List<Uuid> = bookedWithOthers.map { it.businessId }
    }

    private class LockedBusinessRows(
        val assignedRequests: List<AssignedRequestRef>,
        val ownedBusinessIds: List<Uuid>,
        val ownedBusinessClientIds: Set<Uuid>,
    )

    private class BusinessErasure(
        val rows: LockedBusinessRows,
        val cancelled: List<Appointment>,
        val unassigned: List<Appointment>,
        val unassignedRequests: List<AssignedRequestRef>,
        val allowedToUpdate: Map<Uuid, Set<Uuid>>,
    ) {
        val notifiedBusinessIds: List<Uuid> =
            (cancelled + unassigned).map { it.businessId } + unassignedRequests.map { it.businessId }

        fun unassignedByEmployee(): Map<Employment, UnassignedCounts> {
            val appointments = unassigned.groupingBy { Employment(it.businessId, it.employee.id) }.eachCount()
            val requests = unassignedRequests.groupingBy { Employment(it.businessId, it.employeeId) }.eachCount()
            return (appointments.keys + requests.keys).associateWith {
                UnassignedCounts(appointments = appointments[it] ?: 0, requests = requests[it] ?: 0)
            }
        }
    }

    private data class Employment(val businessId: Uuid, val employeeId: Uuid)

    private class UnassignedCounts(val appointments: Int, val requests: Int)

    companion object {
        const val ACCOUNT_DELETED_CANCELLATION_REASON = "User deleted their account"
        const val EMPLOYEE_DELETED_CANCELLATION_REASON = "Employee deleted their account"
    }
}
