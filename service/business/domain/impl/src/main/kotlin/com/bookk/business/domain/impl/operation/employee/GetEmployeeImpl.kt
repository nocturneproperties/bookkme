package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.operation.GetEmployee
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid

internal class GetEmployeeImpl(
    private val employeeDataSource: EmployeeDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val transactionManager: TransactionManager,
) : GetEmployee {
    override suspend fun invoke(
        userId: Uuid,
        businessId: Uuid,
        id: Uuid,
    ): Result<Employee> = transactionManager.transaction {
        businessPermissionDataSource.getPermission(userId, businessId, BusinessResource.EMPLOYEES)
            .assert(PermissionAction.VIEW)
        employeeDataSource.getEmployee(businessId, id) ?: throw GetEmployee.Error.NotFound()
    }
}
