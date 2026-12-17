package com.bookk.business.domain.datasource

import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel
import library.schedule.Schedule
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface EmployeeDataSource {
    suspend fun createEmployee(employee: Employee): Employee
    suspend fun updateEmployee(model: EmployeeUpdateModel): Employee
    suspend fun replaceWorkingWeekOfFollowers(businessId: Uuid, workingWeek: Schedule)
    suspend fun getEmployees(businessId: Uuid): List<Employee>
    suspend fun getActiveEmployees(businessId: Uuid): List<Employee>
    suspend fun countActiveEmployees(businessId: Uuid): Long
    suspend fun getEmployee(businessId: Uuid, id: Uuid): Employee?
    suspend fun setSuspendedAt(id: Uuid, suspendedAt: Instant?): Employee
    suspend fun getEmployeeByUserId(businessId: Uuid, userId: Uuid): Employee?
    suspend fun deleteEmployee(businessId: Uuid, id: Uuid): Boolean
    suspend fun updateIntegratedEmployees(
        userId: Uuid,
        name: String,
        lastName: String,
        email: String,
        phone: String?,
        updatedAt: Instant,
    ): Int

    suspend fun getServiceIds(employeeId: Uuid): List<Uuid>
    suspend fun getEmployeesByService(serviceId: Uuid): List<Employee>
    suspend fun getExistingEmployeeIds(businessId: Uuid, ids: Set<Uuid>): Set<Uuid>
    suspend fun getServiceEmployeeIds(businessId: Uuid, serviceId: Uuid): Set<Uuid>
    suspend fun assignService(businessId: Uuid, serviceId: Uuid, employeeIds: Set<Uuid>)
    suspend fun unassignService(businessId: Uuid, serviceId: Uuid, employeeIds: Set<Uuid>)
    suspend fun getBusinessIdsOfUserForUpdate(userId: Uuid): List<Uuid>
    suspend fun getEmployeesOfUserForUpdate(userId: Uuid): List<Employee>
    suspend fun setLeavesAt(ids: Collection<Uuid>, leavesAt: Instant?)
    suspend fun deleteEmployeesByUserId(userId: Uuid)
    suspend fun getOwnedBusinessMemberUserIds(ownerUserId: Uuid): List<Uuid>
    suspend fun deletePastScheduleDays()
}
