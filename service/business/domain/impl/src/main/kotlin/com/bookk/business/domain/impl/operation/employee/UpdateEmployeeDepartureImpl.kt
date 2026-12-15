package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.operation.UpdateEmployeeDeparture
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.auth.client.deletion.GetAccountDeletion
import com.bookk.server.business.client.api.event.BusinessEvent
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateEmployeeDepartureImpl(
    private val getAccountDeletion: GetAccountDeletion,
    private val employeeDataSource: EmployeeDataSource,
    private val businessDataSource: BusinessDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val transactionManager: TransactionManager,
    private val eventProducer: StandardEventProducer,
) : UpdateEmployeeDeparture {
    override suspend fun invoke(userId: Uuid): Result<Unit> {
        val deletion = getAccountDeletion(userId).getOrElse { return Result.failure(it) }

        return transactionManager.transaction { updateDeparture(userId, deletion.deletesAt) }
    }

    private suspend fun updateDeparture(userId: Uuid, leavesAt: Instant?) {
        val employments = employeeDataSource.getEmployeesOfUserForUpdate(userId)
        val departures = getDepartures(userId, employments.filter { it.leavesAt != leavesAt })
        if (departures.isEmpty()) return

        employeeDataSource.setLeavesAt(departures.map { it.employee.id }, leavesAt)
        departures.forEach { announce(it, leavesAt) }
    }

    private suspend fun getDepartures(userId: Uuid, changed: List<Employee>): List<Departure> {
        if (changed.isEmpty()) return emptyList()
        val businesses = businessDataSource.getBusinessesByIds(changed.map { it.businessId })
            .filter { it.ownerId != userId }
        val managers = businessPermissionDataSource
            .getUserIdsAllowedToUpdate(businesses.map { it.id }, BusinessResource.APPOINTMENTS)
        val employees = changed.associateBy { it.businessId }
        return businesses.map { business ->
            val recipientUserIds = managers[business.id].orEmpty() + business.ownerId - userId
            Departure(employees.getValue(business.id), business, recipientUserIds)
        }
    }

    private suspend fun announce(departure: Departure, leavesAt: Instant?) {
        departure.recipientUserIds.forEach { recipientUserId ->
            if (leavesAt == null) {
                eventProducer.send(departure.staying(recipientUserId))
            } else {
                eventProducer.send(departure.leaving(recipientUserId, leavesAt))
            }
        }
    }

    private class Departure(val employee: Employee, val business: Business, val recipientUserIds: Set<Uuid>) {
        private val employeeName = "${employee.name} ${employee.lastName}".trim()

        fun leaving(recipientUserId: Uuid, leavesAt: Instant): BusinessEvent.EmployeeLeaving {
            return BusinessEvent.EmployeeLeaving(
                recipientUserId = recipientUserId,
                employeeUserId = employee.userId,
                employeeId = employee.id,
                employeeName = employeeName,
                businessId = business.id,
                businessName = business.name,
                leavesAt = leavesAt,
                timeZone = business.timeZone,
            )
        }

        fun staying(recipientUserId: Uuid): BusinessEvent.EmployeeStaying {
            return BusinessEvent.EmployeeStaying(
                recipientUserId = recipientUserId,
                employeeUserId = employee.userId,
                employeeId = employee.id,
                employeeName = employeeName,
                businessId = business.id,
                businessName = business.name,
            )
        }
    }
}
