package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.operation.SetEmployeeSuspension
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.RowLock
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.server.appointments.client.api.employee.GetEmployeeUpcomingBookings
import com.bookk.server.business.client.api.event.BusinessEvent
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class SetEmployeeSuspensionImpl(
    private val employeeDataSource: EmployeeDataSource,
    private val businessDataSource: BusinessDataSource,
    private val getEmployeeUpcomingBookings: GetEmployeeUpcomingBookings,
    private val transactionManager: TransactionManager,
    private val eventProducer: StandardEventProducer,
) : SetEmployeeSuspension {
    override suspend fun invoke(
        requestUserId: Uuid,
        businessId: Uuid,
        employeeId: Uuid,
        suspended: Boolean,
    ): Result<Employee> = runSuspendCatching {
        if (suspended) requireNoUpcomingBookings(requestUserId, businessId, employeeId)

        transactionManager.transactionOrThrow { setSuspension(requestUserId, businessId, employeeId, suspended) }
    }

    private suspend fun requireNoUpcomingBookings(requestUserId: Uuid, businessId: Uuid, employeeId: Uuid) {
        val employee = transactionManager.transactionOrThrow {
            getSuspendableEmployee(requestUserId, businessId, employeeId)
        }
        if (employee.isSuspended) return
        val bookings = getEmployeeUpcomingBookings(businessId, employeeId).getOrThrow()
        if (!bookings.isEmpty()) throw SetEmployeeSuspension.Error.EmployeeHasUpcomingBookings()
    }

    private suspend fun getSuspendableEmployee(requestUserId: Uuid, businessId: Uuid, employeeId: Uuid): Employee {
        if (!businessDataSource.isOwner(requestUserId, businessId)) throw Error.OperationNotAllowed()
        val employee = employeeDataSource.getEmployee(businessId, employeeId) ?: throw Error.NotFound()
        if (businessDataSource.isOwner(employee.userId, businessId)) {
            throw SetEmployeeSuspension.Error.OwnerSuspensionNotAllowed()
        }
        return employee
    }

    private suspend fun setSuspension(
        requestUserId: Uuid,
        businessId: Uuid,
        employeeId: Uuid,
        suspended: Boolean,
    ): Employee {
        val locked = businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) ?: throw Error.NotFound()
        val employee = getSuspendableEmployee(requestUserId, businessId, employeeId)
        if (employee.isSuspended == suspended) return employee
        if (!suspended && employeeDataSource.countActiveEmployees(businessId) >= locked.limits.maxEmployees) {
            throw SetEmployeeSuspension.Error.EmployeesLimitReached()
        }

        val updated = employeeDataSource.setSuspendedAt(employee.id, if (suspended) Clock.System.now() else null)
        announcePermissions(updated, businessId)
        return updated
    }

    private suspend fun announcePermissions(employee: Employee, businessId: Uuid) {
        eventProducer.send(
            BusinessEvent.EmployeePermissionsChanged(
                employeeUserId = employee.userId,
                businessId = businessId,
                permissions = employee.permissions,
                suspended = employee.isSuspended,
                changedAt = Clock.System.now(),
            ),
        )
    }
}
