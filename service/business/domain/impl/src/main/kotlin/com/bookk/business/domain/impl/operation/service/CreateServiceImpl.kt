package com.bookk.business.domain.impl.operation.service

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.api.service.operation.CreateService
import com.bookk.business.domain.api.service.operation.CreateService.Error
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.onConstraintFailure
import library.permissions.PermissionAction
import library.permissions.assert
import kotlin.uuid.Uuid
import com.bookk.core.domain.entity.Error as CoreError

internal class CreateServiceImpl(
    private val dataSource: ServiceDataSource,
    private val businessDataSource: BusinessDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val employeeDataSource: EmployeeDataSource,
    private val transactionManager: TransactionManager,
) : CreateService {

    private val assignment = ServiceEmployeeAssignment(employeeDataSource, businessPermissionDataSource)

    override suspend fun invoke(requestUserId: Uuid, service: Service, employeeIds: List<Uuid>?): Result<Service> {
        val requested = employeeIds.orEmpty().toSet()
        val inputError = validateInput(service, requested)
        if (inputError != null) return Result.failure(inputError)

        return transactionManager.transaction {
            val business = lockBusiness(service.businessId)
            requireServicesUpdate(requestUserId, service.businessId)
            requireBelowServicesLimit(business, service.businessId)

            val created = dataSource.createService(service.storedFor(business))
            assignment.replace(
                requestUserId = requestUserId,
                service = created,
                current = emptySet(),
                requested = requested,
                employeeNotFound = Error::EmployeeNotFound,
            )
            created
        }.onConstraintFailure {
            throw Error.ServiceExist()
        }
    }

    private fun validateInput(service: Service, requested: Set<Uuid>): BusinessError? {
        return when {
            service.name.isBlank() -> Error.ValidationError()
            requested.size > Service.MAX_EMPLOYEES -> Error.EmployeesTooMany()
            else -> null
        }
    }

    private suspend fun lockBusiness(businessId: Uuid): LockedBusiness {
        return businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) ?: throw CoreError.NotFound()
    }

    private suspend fun requireServicesUpdate(requestUserId: Uuid, businessId: Uuid) {
        businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.SERVICES)
            .assert(PermissionAction.UPDATE)
    }

    private suspend fun requireBelowServicesLimit(business: LockedBusiness, businessId: Uuid) {
        val serviceCount = dataSource.countServices(businessId)
        if (serviceCount >= business.limits.maxServices) throw Error.ServicesLimitReached()
    }

    private suspend fun Service.storedFor(business: LockedBusiness): Service {
        val currency = business.supportedCurrencyOrNull() ?: throw Error.BusinessCurrencyInvalid()
        val storedPrice = price.inCurrencyOrNull(currency) ?: throw Error.PricePrecisionInvalid()
        val storedGroup = dataSource.getServiceGroup(group.id, businessId) ?: throw Error.ServiceGroupNotFound()
        return copy(group = storedGroup, price = storedPrice)
    }
}
