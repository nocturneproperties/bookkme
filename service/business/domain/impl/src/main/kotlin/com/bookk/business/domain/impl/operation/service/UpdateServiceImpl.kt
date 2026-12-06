package com.bookk.business.domain.impl.operation.service

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.api.service.operation.UpdateService
import com.bookk.business.domain.api.service.operation.UpdateService.Error
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.onConstraintFailure
import library.permissions.PermissionAction
import library.permissions.assert
import org.joda.money.CurrencyUnit
import kotlin.uuid.Uuid

internal class UpdateServiceImpl(
    private val dataSource: ServiceDataSource,
    private val businessDataSource: BusinessDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val employeeDataSource: EmployeeDataSource,
    private val transactionManager: TransactionManager,
) : UpdateService {
    private val assignment = ServiceEmployeeAssignment(employeeDataSource, businessPermissionDataSource)

    override suspend fun invoke(requestUserId: Uuid, service: Service, employeeIds: List<Uuid>?): Result<Service> {
        val requested = employeeIds?.toSet()
        val inputError = validateInput(service, requested)
        if (inputError != null) return Result.failure(inputError)

        return transactionManager.transaction {
            val businessCurrency = businessDataSource.lockSupportedCurrencyOrNull(service.businessId)
            requireServicesUpdate(requestUserId, service.businessId)

            val edited = dataSource.editService(service.storedIn(businessCurrency))
            if (requested != null) replaceEmployees(requestUserId, edited, requested)
            edited
        }.onConstraintFailure {
            throw Error.ServiceExist()
        }
    }

    private fun validateInput(service: Service, requested: Set<Uuid>?): BusinessError? {
        val hasTooManyEmployees = requested != null && requested.size > Service.MAX_EMPLOYEES
        return when {
            service.name.isBlank() -> Error.ValidationError()
            hasTooManyEmployees -> Error.EmployeesTooMany()
            else -> null
        }
    }

    private suspend fun requireServicesUpdate(requestUserId: Uuid, businessId: Uuid) {
        businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.SERVICES)
            .assert(PermissionAction.UPDATE)
    }

    private suspend fun Service.storedIn(businessCurrency: CurrencyUnit?): Service {
        val currency = businessCurrency ?: throw Error.BusinessCurrencyInvalid()
        val storedPrice = price.inCurrencyOrNull(currency) ?: throw Error.PricePrecisionInvalid()
        val storedGroup = dataSource.getServiceGroup(group.id, businessId) ?: throw Error.ServiceGroupNotFound()
        return copy(group = storedGroup, price = storedPrice)
    }

    private suspend fun replaceEmployees(requestUserId: Uuid, service: Service, requested: Set<Uuid>) {
        val current = employeeDataSource.getServiceEmployeeIds(service.businessId, service.id)
        assignment.replace(requestUserId, service, current, requested, Error::EmployeeNotFound)
    }
}
