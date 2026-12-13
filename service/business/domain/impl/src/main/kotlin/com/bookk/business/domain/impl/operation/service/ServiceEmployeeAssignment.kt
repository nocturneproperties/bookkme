package com.bookk.business.domain.impl.operation.service

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.core.domain.entity.BusinessError
import library.permissions.PermissionAction
import library.permissions.assert
import library.permissions.assertOrSelf
import kotlin.uuid.Uuid

internal class ServiceEmployeeAssignment(
    private val employeeDataSource: EmployeeDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
) {
    suspend fun replace(
        requestUserId: Uuid,
        service: Service,
        current: Set<Uuid>,
        requested: Set<Uuid>,
        employeeNotFound: () -> BusinessError,
    ) {
        val added = requested - current
        val removed = current - requested
        if (added.isEmpty() && removed.isEmpty()) return
        requireMayAssign(requestUserId, service.businessId, added + removed)
        if (added.isNotEmpty()) {
            val existing = employeeDataSource.getExistingEmployeeIds(service.businessId, added)
            if (existing.size != added.size) throw employeeNotFound()
            employeeDataSource.assignService(service.businessId, service.id, added)
        }
        if (removed.isNotEmpty()) employeeDataSource.unassignService(service.businessId, service.id, removed)
    }

    private suspend fun requireMayAssign(requestUserId: Uuid, businessId: Uuid, changed: Set<Uuid>) {
        val permission = businessPermissionDataSource.getPermission(
            userId = requestUserId,
            businessId = businessId,
            resource = BusinessResource.EMPLOYEES,
        )
        val caller = employeeDataSource.getEmployeeByUserId(businessId, requestUserId)
        if (caller == null) {
            permission.assert(PermissionAction.UPDATE)
        } else {
            permission.assertOrSelf(PermissionAction.UPDATE, caller.id, changed)
        }
    }
}
